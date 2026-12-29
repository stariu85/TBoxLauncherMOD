package vad.dashing.tbox.mbcan

import android.content.Context
import android.content.ServiceConnection
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import vad.dashing.tbox.AppContextHolder
import vad.dashing.tbox.DRIVE_MODE_WIDGET_DATA_KEY
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.FRONT_LEFT_SEAT_HEAT_VENT_SINGLE_WIDGET_DATA_KEY
import vad.dashing.tbox.FRONT_RIGHT_SEAT_HEAT_VENT_SINGLE_WIDGET_DATA_KEY
import vad.dashing.tbox.PARKING_RADAR_WIDGET_DATA_KEY
import vad.dashing.tbox.REAR_LEFT_SEAT_HEAT_WIDGET_DATA_KEY
import vad.dashing.tbox.REAR_RIGHT_SEAT_HEAT_WIDGET_DATA_KEY
import vad.dashing.tbox.WIPER_MAINTENANCE_WIDGET_DATA_KEY
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.concurrent.Executors

private fun vhalNowElapsedMs(): Long = try {
    SystemClock.elapsedRealtime()
} catch (_: Throwable) {
    System.currentTimeMillis()
}

private class CarPropertyBridge(private val context: Context) {
    private var car: Any? = null
    private var carDisconnectMethod: Method? = null
    private var propertyManager: Any? = null
    private var getIntPropertyMethod: Method? = null
    private var getFloatPropertyMethod: Method? = null
    private var getBooleanPropertyMethod: Method? = null
    private var setIntPropertyMethod: Method? = null
    private var registerListenerMethod: Method? = null
    private var unregisterListenerMethod: Method? = null
    private var listenerInterfaceClass: Class<*>? = null
    @Volatile
    private var eventGetPropertyIdMethod: Method? = null
    @Volatile
    private var eventGetAreaIdMethod: Method? = null
    @Volatile
    private var eventGetValueMethod: Method? = null
    private var pushListener: Any? = null
    private val registeredPushPropertyIds = mutableSetOf<Int>()
    private val lastCanRxLogNsByKey = java.util.concurrent.ConcurrentHashMap<Long, Long>()
    @Volatile
    private var onPushPropertyChanged: ((propertyId: Int, areaId: Int, value: Any?) -> Unit)? = null
    @Volatile
    private var onPushPropertyError: ((propertyId: Int, areaId: Int) -> Unit)? = null
    @Volatile
    private var serviceConnected: Boolean = false
    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: android.content.ComponentName?, service: android.os.IBinder?) {
            serviceConnected = true
            Android10VhalRepository.logInfo("Car service connected")
        }

        override fun onServiceDisconnected(name: android.content.ComponentName?) {
            serviceConnected = false
            Android10VhalRepository.logWarn("Car service disconnected")
        }
    }

    fun connect(): MbCanAvailability {
        return runCatching {
            val carClass = Class.forName("android.car.Car")
            val carInstance = createCar(carClass)
                ?: throw IllegalStateException("Car instance is null")
            carClass.getMethod("connect").invoke(carInstance)
            waitForServiceConnection()

            val propertyService = runCatching {
                carClass.getField("PROPERTY_SERVICE").get(null) as String
            }.getOrDefault("property")
            val manager = acquirePropertyManager(carClass, carInstance, propertyService)
            car = carInstance
            carDisconnectMethod = runCatching { carClass.getMethod("disconnect") }.getOrNull()
            propertyManager = manager
            val mgrClass = manager.javaClass
            getIntPropertyMethod = runCatching {
                mgrClass.getMethod("getIntProperty", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            }.getOrNull()
            getFloatPropertyMethod = runCatching {
                mgrClass.getMethod("getFloatProperty", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            }.getOrNull()
            getBooleanPropertyMethod = runCatching {
                mgrClass.getMethod("getBooleanProperty", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            }.getOrNull()
            setIntPropertyMethod = runCatching {
                mgrClass.getMethod(
                    "setIntProperty",
                    Int::class.javaPrimitiveType,
                    Int::class.javaPrimitiveType,
                    Int::class.javaPrimitiveType
                )
            }.getOrNull()
            Android10VhalRepository.logInfo("VHAL connected, propertyService=$propertyService")
        }.fold(
            onSuccess = { MbCanAvailability.Available },
            onFailure = {
                val root = (it as? java.lang.reflect.InvocationTargetException)?.targetException ?: it
                val msg = "VHAL connect failed: ${root.javaClass.simpleName}: ${root.message}"
                Android10VhalRepository.logError(msg)
                MbCanAvailability.Unavailable(msg)
            }
        )
    }

    private fun waitForServiceConnection(timeoutMs: Long = 2_500L, stepMs: Long = 50L) {
        val start = vhalNowElapsedMs()
        while (!serviceConnected && (vhalNowElapsedMs() - start) < timeoutMs) {
            Thread.sleep(stepMs)
        }
    }

    private fun acquirePropertyManager(
        carClass: Class<*>,
        carInstance: Any,
        propertyService: String,
    ): Any {
        var lastError: Throwable? = null
        val getCarManagerMethod = carClass.getMethod("getCarManager", String::class.java)
        repeat(20) {
            val manager = runCatching {
                getCarManagerMethod.invoke(carInstance, propertyService)
            }.onFailure { lastError = it }.getOrNull()
            if (manager != null) return manager
            Thread.sleep(100L)
        }
        throw IllegalStateException("CarPropertyManager is null: ${lastError?.javaClass?.simpleName}: ${lastError?.message}")
    }

    private fun createCar(carClass: Class<*>): Any? {
        // Matches confirmed working path from latest production logs and stock apps.
        // Keep only Car.createCar(Context, ServiceConnection).
        val method2 = runCatching {
            carClass.getMethod("createCar", Context::class.java, ServiceConnection::class.java)
        }.getOrNull()
        if (method2 != null) {
            Android10VhalRepository.logInfo("Using Car.createCar(Context, ServiceConnection)")
            return method2.invoke(null, context, serviceConnection)
        }
        Android10VhalRepository.logError("Missing Car.createCar(Context, ServiceConnection)")
        return null
    }

    fun disconnect() {
        runCatching { syncPushSubscriptions(emptySet()) }
        runCatching {
            val c = car ?: return
            (carDisconnectMethod ?: c.javaClass.getMethod("disconnect")).invoke(c)
            Android10VhalRepository.logInfo("VHAL disconnected")
        }.onFailure {
            Android10VhalRepository.logWarn(
                "VHAL disconnect error: ${it.javaClass.simpleName}: ${it.message}"
            )
        }
        serviceConnected = false
        car = null
        carDisconnectMethod = null
        propertyManager = null
        getIntPropertyMethod = null
        getFloatPropertyMethod = null
        getBooleanPropertyMethod = null
        setIntPropertyMethod = null
        registerListenerMethod = null
        unregisterListenerMethod = null
        pushListener = null
        registeredPushPropertyIds.clear()
        onPushPropertyChanged = null
        onPushPropertyError = null
    }

    fun getIntProperty(propertyId: Int, areaId: Int = 0): Int? {
        val manager = propertyManager ?: return null
        val method = getIntPropertyMethod ?: return null
        return runCatching {
            method.invoke(manager, propertyId, areaId) as Int
        }.onFailure {
            Android10VhalRepository.logReadFailure(propertyId, areaId, it)
        }.getOrNull()
    }

    fun getFloatProperty(propertyId: Int, areaId: Int = 0): Float? {
        val manager = propertyManager ?: return null
        val method = getFloatPropertyMethod ?: return null
        return runCatching {
            method.invoke(manager, propertyId, areaId) as Float
        }.onFailure {
            Android10VhalRepository.logReadFailure(propertyId, areaId, it)
        }.getOrNull()
    }

    fun getBooleanPropertyQuiet(propertyId: Int, areaId: Int = 0): Boolean? {
        val manager = propertyManager ?: return null
        val method = getBooleanPropertyMethod ?: return null
        return runCatching {
            method.invoke(manager, propertyId, areaId) as Boolean
        }.getOrNull()
    }

    fun getIntPropertyQuiet(propertyId: Int, areaId: Int = 0): Int? {
        val manager = propertyManager ?: return null
        val method = getIntPropertyMethod ?: return null
        return runCatching {
            method.invoke(manager, propertyId, areaId) as Int
        }.getOrNull()
    }

    fun setIntProperty(propertyId: Int, value: Int, areaId: Int = 0): Boolean {
        val manager = propertyManager ?: return false
        val method = setIntPropertyMethod ?: return false
        return runCatching {
            method.invoke(manager, propertyId, areaId, value)
            true
        }.onFailure {
            Android10VhalRepository.logWriteFailure(propertyId, areaId, value, it)
        }.getOrDefault(false)
    }

    fun setPushCallbacks(
        onChange: (propertyId: Int, areaId: Int, value: Any?) -> Unit,
        onError: (propertyId: Int, areaId: Int) -> Unit
    ) {
        onPushPropertyChanged = onChange
        onPushPropertyError = onError
    }

    fun syncPushSubscriptions(propertyIds: Set<Int>) {
        val manager = propertyManager ?: return
        val listener = ensurePushListener()
        val listenerIface = listenerInterfaceClass ?: listener.javaClass.interfaces.first()
        val unregMethod = unregisterListenerMethod ?: runCatching {
            manager.javaClass.getMethod("unregisterListener", listenerIface, Int::class.javaPrimitiveType)
        }.getOrNull()?.also { unregisterListenerMethod = it }
        val regMethod = registerListenerMethod ?: runCatching {
            manager.javaClass.getMethod(
                "registerListener",
                listenerIface,
                Int::class.javaPrimitiveType,
                Float::class.javaPrimitiveType
            )
        }.getOrNull()?.also { registerListenerMethod = it }
        val toRemove = registeredPushPropertyIds - propertyIds
        val toAdd = propertyIds - registeredPushPropertyIds
        toRemove.forEach { propertyId ->
            runCatching {
                requireNotNull(unregMethod) { "unregisterListener missing" }
                    .invoke(manager, listener, propertyId)
                registeredPushPropertyIds.remove(propertyId)
                Android10VhalRepository.logDebug("VHAL push unregistered propertyId=$propertyId")
            }.onFailure {
                Android10VhalRepository.logWarn(
                    "VHAL push unregister failed propertyId=$propertyId " +
                        "error=${it.javaClass.simpleName}: ${it.message}"
                )
            }
        }
        toAdd.forEach { propertyId ->
            runCatching {
                Android10VhalRepository.logPropertyConfigOnce(manager, propertyId)
                val candidateRates = linkedSetOf(
                    Android10VhalRepository.pushRateForPropertyId(propertyId),
                    0.0f,
                    1.0f,
                    5.0f
                )
                var registered = false
                var lastError: Throwable? = null
                for (rateHz in candidateRates) {
                    val attempt = runCatching {
                        requireNotNull(regMethod) { "registerListener missing" }
                            .invoke(manager, listener, propertyId, rateHz)
                    }
                    if (attempt.isSuccess) {
                        val accepted = (attempt.getOrNull() as? Boolean) ?: true
                        if (accepted) {
                            registeredPushPropertyIds.add(propertyId)
                            Android10VhalRepository.logDebug("VHAL push registered propertyId=$propertyId rate=$rateHz")
                            registered = true
                            break
                        } else {
                            Android10VhalRepository.logWarn("VHAL push register rejected propertyId=$propertyId rate=$rateHz")
                        }
                    } else {
                        val root = unwrapReflectionThrowable(attempt.exceptionOrNull())
                        lastError = root
                        Android10VhalRepository.logWarn(
                            "VHAL push register attempt failed propertyId=$propertyId rate=$rateHz " +
                                "error=${root.javaClass.simpleName}: ${root.message}"
                        )
                    }
                }
                if (!registered) {
                    val root = unwrapReflectionThrowable(lastError)
                    throw IllegalStateException(
                        "All registerListener attempts failed propertyId=$propertyId " +
                            "error=${root.javaClass.simpleName}: ${root.message}",
                        root
                    )
                }
            }.onFailure {
                val root = unwrapReflectionThrowable(it)
                Android10VhalRepository.logWarn(
                    "VHAL push register failed propertyId=$propertyId " +
                        "error=${root.javaClass.simpleName}: ${root.message}"
                )
            }
        }
    }

    private fun unwrapReflectionThrowable(throwable: Throwable?): Throwable {
        var current = throwable ?: return IllegalStateException("Unknown reflection error")
        while (current is java.lang.reflect.InvocationTargetException && current.targetException != null) {
            current = current.targetException
        }
        return current
    }

    private fun ensurePushListener(): Any {
        pushListener?.let { return it }
        val listenerInterface = Class.forName("android.car.hardware.property.CarPropertyManager\$CarPropertyEventListener")
        listenerInterfaceClass = listenerInterface
        val proxy = Proxy.newProxyInstance(
            listenerInterface.classLoader,
            arrayOf(listenerInterface)
        ) { proxyObj, method, args ->
            when {
                method.declaringClass == Any::class.java && method.name == "hashCode" ->
                    System.identityHashCode(proxyObj)
                method.declaringClass == Any::class.java && method.name == "equals" ->
                    (proxyObj === args?.getOrNull(0))
                method.declaringClass == Any::class.java && method.name == "toString" ->
                    "CarPropertyEventListenerProxy@" + Integer.toHexString(System.identityHashCode(proxyObj))
                method.name == "onChangeEvent" -> {
                    val event = args?.getOrNull(0) ?: return@newProxyInstance null
                    val eventCls = event.javaClass
                    val propIdMethod = eventGetPropertyIdMethod ?: runCatching {
                        eventCls.getMethod("getPropertyId")
                    }.getOrNull()?.also { eventGetPropertyIdMethod = it }
                    val areaIdMethod = eventGetAreaIdMethod ?: runCatching {
                        eventCls.getMethod("getAreaId")
                    }.getOrNull()?.also { eventGetAreaIdMethod = it }
                    val valueMethod = eventGetValueMethod ?: runCatching {
                        eventCls.getMethod("getValue")
                    }.getOrNull()?.also { eventGetValueMethod = it }
                    val propertyId = runCatching {
                        propIdMethod?.invoke(event) as? Int
                    }.getOrNull() ?: return@newProxyInstance null
                    val areaId = runCatching {
                        areaIdMethod?.invoke(event) as? Int
                    }.getOrNull() ?: 0
                    val value = runCatching {
                        valueMethod?.invoke(event)
                    }.getOrNull()
                    if (DclLogRecorder.isLoggingActive()) {
                        val key = (propertyId.toLong() shl 32) or (areaId.toLong() and 0xFFFF_FFFFL)
                        val nowNs = SystemClock.elapsedRealtimeNanos()
                        val prevNs = lastCanRxLogNsByKey[key] ?: 0L
                        if (prevNs == 0L || nowNs - prevNs >= 500_000_000L) {
                            if (lastCanRxLogNsByKey.size > 256) {
                                lastCanRxLogNsByKey.clear()
                            }
                            lastCanRxLogNsByKey[key] = nowNs
                            DclLogRecorder.log("CAN_RX_VHAL", "propId=$propertyId areaId=$areaId value=$value")
                        }
                    }
                    onPushPropertyChanged?.invoke(propertyId, areaId, value)
                    null
                }
                method.name == "onErrorEvent" -> {
                    val propertyId = (args?.getOrNull(0) as? Number)?.toInt()
                        ?: return@newProxyInstance null
                    val areaId = (args.getOrNull(1) as? Number)?.toInt() ?: 0
                    onPushPropertyError?.invoke(propertyId, areaId)
                    null
                }
                else -> null
            }
        }
        pushListener = proxy
        return proxy
    }
}

object Android10VhalRepository {
    private val VHAL_ENGINE_RPM_PROPERTY_ID = FirmwareVehicleJsonMapper.VHAL_ENGINE_RPM_PROPERTY_ID
    private val VHAL_ENGINE_TEMPERATURE_PROPERTY_ID = FirmwareVehicleJsonMapper.VHAL_ENGINE_TEMPERATURE_PROPERTY_ID
    private val VHAL_CAR_SPEED_PROPERTY_ID = FirmwareVehicleJsonMapper.VHAL_CAR_SPEED_PROPERTY_ID
    private const val VHAL_DRIVER_DOOR_STS = 289412336
    private const val VHAL_PASSENGER_DOOR_STS = 289412337
    private const val VHAL_REAR_RIGHT_DOOR_STS = 289412339
    private const val VHAL_REAR_LEFT_DOOR_STS = 289412340
    private const val VHAL_HOOD_STS = 289412338
    private const val VHAL_TAILGATE_STS = 289412273
    private const val VHAL_PARKING_BRAKE_ON = 287310850 // VehiclePropertyIds.PARKING_BRAKE_ON (0x11200402)
    private const val VHAL_REVERSE_GEAR_SWITCH = 289412135 // R_0400_CEM_2_ReverseGearSwitch
    private const val VHAL_GEAR_SELECTION = 289408000 // VehiclePropertyIds.GEAR_SELECTION
    private const val VHAL_CURRENT_GEAR = 289408001 // VehiclePropertyIds.CURRENT_GEAR
    private const val VHAL_SUNSHADE_CMD_STS_PROPERTY_ID = 289412302 // R_0402_CEM_Abat_VentCMDSts
    private const val VHAL_SUNROOF_CMD_STS_PROPERTY_ID = 289412303 // R_0402_CEM_PSRFCMDSts
    private const val VHAL_FL_WIN_POSITION_PROPERTY_ID = 289412305 // R_0402_CEM_4_FL_WIN_Position
    private const val VHAL_FR_WIN_POSITION_PROPERTY_ID = 289412308 // R_0402_CEM_4_FR_WIN_Position
    private const val VHAL_RL_WIN_POSITION_PROPERTY_ID = 289412307 // R_0402_CEM_4_RL_WIN_Position
    private const val VHAL_RR_WIN_POSITION_PROPERTY_ID = 289412306 // R_0402_CEM_4_RR_WIN_Position
    private const val VHAL_ENGINE_RPM_SCALE = 4f
    private const val VHAL_ENGINE_TEMPERATURE_SCALE = 0.75f
    private const val VHAL_ENGINE_TEMPERATURE_OFFSET = -48f
    private const val NORMAL_POLL_INTERVAL_MS = 30_000L
    private const val BURST_POLL_INTERVAL_MS = 1_500L
    private const val BURST_DURATION_MS = 15_000L
    private const val LOG_TAG = "VHAL_A10"
    private const val CAR_INFO_PERMISSION = "android.car.permission.CAR_INFO"
    private const val CAR_ENGINE_DETAILED_PERMISSION = "android.car.permission.CAR_ENGINE_DETAILED"
    private const val PUSH_RATE_ON_CHANGE = 0.0f
    private const val PUSH_RATE_CONTINUOUS = 1.0f
    private const val CLEAR_SOURCE_PUSH_DEBOUNCE_MS = 3 * 60_000L
    private const val PUSH_STATE_COALESCE_MS = 200L
    private const val PUSH_DEBUG_LOG_COALESCE_MS = 1_000L
    private val carSettingsZeroToSixRange = 0..6
    private val loggedPropertyConfigs = mutableSetOf<Int>()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val stateApplyDispatcher = Executors.newSingleThreadExecutor { runnable ->
        Thread(
            {
                vad.dashing.tbox.ui.launcher.LauncherCpuAffinity
                    .applyOptionalServiceBackgroundAffinityOnCurrentThread("vhal-state-apply")
                runnable.run()
            },
            "vhal-state-apply",
        ).apply { isDaemon = true }
    }.asCoroutineDispatcher()
    private val debouncedClearSourceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val pendingDebouncedClearJobs = java.util.concurrent.ConcurrentHashMap<String, Job>()
    private val pushCoalesceHandler = Handler(Looper.getMainLooper())
    private val pendingPushStateLock = Any()
    private val pendingPushState = mutableMapOf<Int, Any?>()
    private var pushStateFlushScheduled = false
    private val flushPushStateRunnable = Runnable { flushPendingPushState() }
    private val pendingPushDebugLock = Any()
    private val pendingPushDebug = mutableMapOf<Int, PushDebugBucket>()
    private var pushDebugFlushScheduled = false
    private val flushPushDebugRunnable = Runnable { flushPendingPushDebug() }
    private val sourceSignals = mutableMapOf<String, Set<MbCanSignal>>()
    private val sourceMutex = Mutex()
    private val lifecycleMutex = Mutex()
    private var pollJob: Job? = null
    @Volatile
    private var bridge: CarPropertyBridge? = null
    @Volatile
    private var burstUntilMs: Long = 0L
    private val readErrorsLogged = mutableSetOf<String>()
    private val writeErrorsLogged = mutableSetOf<String>()
    private var lastAvailabilityReason: String? = null
    @Volatile
    private var carInfoPermissionDenied: Boolean = false
    @Volatile
    private var vhalPollingEnabled: Boolean = false

    fun isPollingEnabled(): Boolean = vhalPollingEnabled

    internal fun setPollingEnabled(enabled: Boolean) {
        vhalPollingEnabled = enabled
        if (!enabled) {
            lastAvailabilityReason = null
            _availability.value = MbCanAvailability.Unavailable("Android 10 VHAL disabled (Android 9)")
        }
    }

    private val widgetKeyToSignalMap: Map<String, MbCanSignal> = mapOf(
        "steeringWheelHeatWidget" to MbCanSignal.SteeringWheelHeat,
        WIPER_MAINTENANCE_WIDGET_DATA_KEY to MbCanSignal.WiperMaintenance,
        PARKING_RADAR_WIDGET_DATA_KEY to MbCanSignal.ParkingRadar,
        "frontWindscreenHeatWidget" to MbCanSignal.FrontWindscreenHeat,
        "rearWindowMirrorsDefrostWidget" to MbCanSignal.HvacDefroster,
        "hvacAirRecirculationWidget" to MbCanSignal.HvacAirRecirculation,
        "hvacAcWidget" to MbCanSignal.HvacAcPower,
        "hvacAutoWidget" to MbCanSignal.HvacAutoState,
        "hvacDefrosterFrontWidget" to MbCanSignal.HvacDefrosterFront,
        "hvac_pm25" to MbCanSignal.HvacPm25,
        "hvacPm25Widget" to MbCanSignal.HvacPm25,
        DRIVE_MODE_WIDGET_DATA_KEY to MbCanSignal.CarSettingsVehicleParams,
        "frontLeftSeatHeatVentWidget" to MbCanSignal.FrontLeftSeatMode,
        "frontRightSeatHeatVentWidget" to MbCanSignal.FrontRightSeatMode,
        FRONT_LEFT_SEAT_HEAT_VENT_SINGLE_WIDGET_DATA_KEY to MbCanSignal.FrontLeftSeatMode,
        FRONT_RIGHT_SEAT_HEAT_VENT_SINGLE_WIDGET_DATA_KEY to MbCanSignal.FrontRightSeatMode,
        REAR_LEFT_SEAT_HEAT_WIDGET_DATA_KEY to MbCanSignal.RearLeftSeatMode,
        REAR_RIGHT_SEAT_HEAT_WIDGET_DATA_KEY to MbCanSignal.RearRightSeatMode,
    )

    private val _availability = MutableStateFlow<MbCanAvailability>(MbCanAvailability.Unknown)
    val availability: StateFlow<MbCanAvailability> = _availability.asStateFlow()

    private val _steeringWheelHeatState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val steeringWheelHeatState: StateFlow<MbCanBinaryState> = _steeringWheelHeatState.asStateFlow()
    private val _wiperMaintenanceState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val wiperMaintenanceState: StateFlow<MbCanBinaryState> = _wiperMaintenanceState.asStateFlow()
    private val _parkingRadarState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val parkingRadarState: StateFlow<MbCanBinaryState> = _parkingRadarState.asStateFlow()
    private val _frontWindscreenHeatState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val frontWindscreenHeatState: StateFlow<MbCanBinaryState> = _frontWindscreenHeatState.asStateFlow()
    private val _hvacDefrosterState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val hvacDefrosterState: StateFlow<MbCanBinaryState> = _hvacDefrosterState.asStateFlow()
    private val _hvacAirRecirculationState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val hvacAirRecirculationState: StateFlow<MbCanBinaryState> = _hvacAirRecirculationState.asStateFlow()
    private val _hvacAcPowerState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val hvacAcPowerState: StateFlow<MbCanBinaryState> = _hvacAcPowerState.asStateFlow()
    private val _hvacAutoState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val hvacAutoState: StateFlow<MbCanBinaryState> = _hvacAutoState.asStateFlow()
    private val _hvacSyncState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val hvacSyncState: StateFlow<MbCanBinaryState> = _hvacSyncState.asStateFlow()
    private val _hvacPm25State = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val hvacPm25State: StateFlow<MbCanBinaryState> = _hvacPm25State.asStateFlow()

    fun updateHvacPm25StateFromCan(state: MbCanBinaryState) {
        _hvacPm25State.value = state
    }
    private val _hvacDefrosterFrontState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val hvacDefrosterFrontState: StateFlow<MbCanBinaryState> = _hvacDefrosterFrontState.asStateFlow()
    private val _tjaIcaState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val tjaIcaState: StateFlow<MbCanBinaryState> = _tjaIcaState.asStateFlow()

    private val _audioVolumeSpeedState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val audioVolumeSpeedState: StateFlow<MbCanBinaryState> = _audioVolumeSpeedState.asStateFlow()
    private val _audioVolumeSpeedModeState = MutableStateFlow<Int?>(null)
    val audioVolumeSpeedModeState: StateFlow<Int?> = _audioVolumeSpeedModeState.asStateFlow()
    private val _audioVolumeState = MutableStateFlow<Int?>(null)
    val audioVolumeState: StateFlow<Int?> = _audioVolumeState.asStateFlow()
    private val _audioVolumeLastNonZeroInSession = MutableStateFlow<Int?>(null)
    private val _engineRpmState = MutableStateFlow<Float?>(null)
    val engineRpmState: StateFlow<Float?> = _engineRpmState.asStateFlow()
    private val _engineTemperatureState = MutableStateFlow<Float?>(null)
    val engineTemperatureState: StateFlow<Float?> = _engineTemperatureState.asStateFlow()
    private val _carSpeedState = MutableStateFlow<Float?>(null)
    val carSpeedState: StateFlow<Float?> = _carSpeedState.asStateFlow()

    private val _frontLeftSeatModeState = MutableStateFlow<MbCanSeatModeState>(MbCanSeatModeState.Unknown)
    val frontLeftSeatModeState: StateFlow<MbCanSeatModeState> = _frontLeftSeatModeState.asStateFlow()
    private val _frontRightSeatModeState = MutableStateFlow<MbCanSeatModeState>(MbCanSeatModeState.Unknown)
    val frontRightSeatModeState: StateFlow<MbCanSeatModeState> = _frontRightSeatModeState.asStateFlow()
    private val _rearLeftSeatModeState = MutableStateFlow<MbCanSeatModeState>(MbCanSeatModeState.Unknown)
    val rearLeftSeatModeState: StateFlow<MbCanSeatModeState> = _rearLeftSeatModeState.asStateFlow()
    private val _rearRightSeatModeState = MutableStateFlow<MbCanSeatModeState>(MbCanSeatModeState.Unknown)
    val rearRightSeatModeState: StateFlow<MbCanSeatModeState> = _rearRightSeatModeState.asStateFlow()

    private val _carSettingsEpsMode = MutableStateFlow<Int?>(null)
    val carSettingsEpsMode: StateFlow<Int?> = _carSettingsEpsMode.asStateFlow()
    private val _carSettingsDriveMode = MutableStateFlow<Int?>(null)
    val carSettingsDriveMode: StateFlow<Int?> = _carSettingsDriveMode.asStateFlow()
    private val _carSettingsDriveMode6dctWet = MutableStateFlow<Int?>(null)
    val carSettingsDriveMode6dctWet: StateFlow<Int?> = _carSettingsDriveMode6dctWet.asStateFlow()
    private val _lasModeRaw = MutableStateFlow<Int?>(null)
    val lasModeRaw: StateFlow<Int?> = _lasModeRaw.asStateFlow()

    // Chassis / ADAS
    private val _avhState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val avhState: StateFlow<MbCanBinaryState> = _avhState.asStateFlow()
    private val _hdcState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val hdcState: StateFlow<MbCanBinaryState> = _hdcState.asStateFlow()
    private val _espOffState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val espOffState: StateFlow<MbCanBinaryState> = _espOffState.asStateFlow()
    private val _hmaState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val hmaState: StateFlow<MbCanBinaryState> = _hmaState.asStateFlow()
    private val _bsdState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val bsdState: StateFlow<MbCanBinaryState> = _bsdState.asStateFlow()
    private val _dowState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val dowState: StateFlow<MbCanBinaryState> = _dowState.asStateFlow()
    private val _fcwState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val fcwState: StateFlow<MbCanBinaryState> = _fcwState.asStateFlow()
    private val _slaOnOffState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val slaOnOffState: StateFlow<MbCanBinaryState> = _slaOnOffState.asStateFlow()
    private val _accTimeGap = MutableStateFlow<AccTimeGap?>(null)
    val accTimeGap: StateFlow<AccTimeGap?> = _accTimeGap.asStateFlow()
    private val _fcwSensitivity = MutableStateFlow<FcwSensitivity?>(null)
    val fcwSensitivity: StateFlow<FcwSensitivity?> = _fcwSensitivity.asStateFlow()
    private val _ldwSensitivity = MutableStateFlow<LdwSensitivity?>(null)
    val ldwSensitivity: StateFlow<LdwSensitivity?> = _ldwSensitivity.asStateFlow()

    // Locks
    private val _autoLockState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val autoLockState: StateFlow<MbCanBinaryState> = _autoLockState.asStateFlow()
    private val _autoUnlockState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val autoUnlockState: StateFlow<MbCanBinaryState> = _autoUnlockState.asStateFlow()
    private val _followMeHomeMode = MutableStateFlow<FollowMeHomeMode?>(null)
    val followMeHomeMode: StateFlow<FollowMeHomeMode?> = _followMeHomeMode.asStateFlow()
    private val _driverUnlockMode = MutableStateFlow<Int?>(null)
    val driverUnlockMode: StateFlow<Int?> = _driverUnlockMode.asStateFlow()
    private val _remoteLockFeedback = MutableStateFlow<Int?>(null)
    val remoteLockFeedback: StateFlow<Int?> = _remoteLockFeedback.asStateFlow()

    // Lights
    private val _headlightModeRaw = MutableStateFlow<Int?>(null)
    val headlightModeRaw: StateFlow<Int?> = _headlightModeRaw.asStateFlow()
    private val _rearFogState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val rearFogState: StateFlow<MbCanBinaryState> = _rearFogState.asStateFlow()
    private val _lowBeamHeight = MutableStateFlow<Int?>(null)
    val lowBeamHeight: StateFlow<Int?> = _lowBeamHeight.asStateFlow()
    private val _turnFlashCount = MutableStateFlow<Int?>(null)
    val turnFlashCount: StateFlow<Int?> = _turnFlashCount.asStateFlow()

    // Ambient light
    private val _atmoLightMode = MutableStateFlow<Int?>(null)
    val atmoLightMode: StateFlow<Int?> = _atmoLightMode.asStateFlow()
    private val _atmoLightBrightness = MutableStateFlow<Int?>(null)
    val atmoLightBrightness: StateFlow<Int?> = _atmoLightBrightness.asStateFlow()
    private val _atmoLightColor = MutableStateFlow<Int?>(null)
    val atmoLightColor: StateFlow<Int?> = _atmoLightColor.asStateFlow()
    private val _atmoLightStaticEffect = MutableStateFlow<Int?>(null)
    val atmoLightStaticEffect: StateFlow<Int?> = _atmoLightStaticEffect.asStateFlow()
    private val _atmoLight64Colour = MutableStateFlow<Int?>(null)
    val atmoLight64Colour: StateFlow<Int?> = _atmoLight64Colour.asStateFlow()
    private val _atmoLightMusicRhythm = MutableStateFlow<Int?>(null)
    val atmoLightMusicRhythm: StateFlow<Int?> = _atmoLightMusicRhythm.asStateFlow()
    private val _atmoLightDriveModeLink = MutableStateFlow<Int?>(null)
    val atmoLightDriveModeLink: StateFlow<Int?> = _atmoLightDriveModeLink.asStateFlow()
    private val _atmoLightWelcomeLamp = MutableStateFlow<Int?>(null)
    val atmoLightWelcomeLamp: StateFlow<Int?> = _atmoLightWelcomeLamp.asStateFlow()

    // Wipers & Mirrors
    private val _wiperSensitivity = MutableStateFlow<Int?>(null)
    val wiperSensitivity: StateFlow<Int?> = _wiperSensitivity.asStateFlow()
    private val _rearWiperState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val rearWiperState: StateFlow<MbCanBinaryState> = _rearWiperState.asStateFlow()
    private val _mirrorAutoFoldState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val mirrorAutoFoldState: StateFlow<MbCanBinaryState> = _mirrorAutoFoldState.asStateFlow()

    // Windows / Sunshade / Sunroof
    private val _bodyComfortRaw = MutableStateFlow(BodyComfortRawRead())
    val bodyComfortRaw: StateFlow<BodyComfortRawRead> = _bodyComfortRaw.asStateFlow()

    // Climate extra
    private val _hvacCustomMode = MutableStateFlow<HvacCustomMode?>(null)
    val hvacCustomMode: StateFlow<HvacCustomMode?> = _hvacCustomMode.asStateFlow()
    private val _hvacAcMaxState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val hvacAcMaxState: StateFlow<MbCanBinaryState> = _hvacAcMaxState.asStateFlow()
    private val _firstBlowingState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val firstBlowingState: StateFlow<MbCanBinaryState> = _firstBlowingState.asStateFlow()
    private val _btReduceFanState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val btReduceFanState: StateFlow<MbCanBinaryState> = _btReduceFanState.asStateFlow()
    private val _autoVentilationState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val autoVentilationState: StateFlow<MbCanBinaryState> = _autoVentilationState.asStateFlow()

    // HUD / Screens
    private val _hudSwitchState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val hudSwitchState: StateFlow<MbCanBinaryState> = _hudSwitchState.asStateFlow()
    private val _hudHeight = MutableStateFlow<Int?>(null)
    val hudHeight: StateFlow<Int?> = _hudHeight.asStateFlow()
    private val _hudBrightness = MutableStateFlow<Int?>(null)
    val hudBrightness: StateFlow<Int?> = _hudBrightness.asStateFlow()
    private val _hudDisplayMode = MutableStateFlow<Int?>(null)
    val hudDisplayMode: StateFlow<Int?> = _hudDisplayMode.asStateFlow()
    private val _hudAutoBrightnessState = MutableStateFlow<MbCanBinaryState>(MbCanBinaryState.Unknown)
    val hudAutoBrightnessState: StateFlow<MbCanBinaryState> = _hudAutoBrightnessState.asStateFlow()
    private val _icmBrightnessMode = MutableStateFlow<Int?>(null)
    val icmBrightnessMode: StateFlow<Int?> = _icmBrightnessMode.asStateFlow()
    private val _icmManualBrightness = MutableStateFlow<Int?>(null)
    val icmManualBrightness: StateFlow<Int?> = _icmManualBrightness.asStateFlow()
    private val _overspeedAlarmKmh = MutableStateFlow<Int?>(null)
    val overspeedAlarmKmh: StateFlow<Int?> = _overspeedAlarmKmh.asStateFlow()

    private val ambientLightPropertyIds: List<Int> = listOf(
        MbCanKnownVehiclePropertyId.ATMO_LIGHT_BRIGHT,
        MbCanKnownVehiclePropertyId.ATMO_LIGHT_BRIGHTNESS,
        MbCanKnownVehiclePropertyId.ATMO_LIGHT_COLOR,
        MbCanKnownVehiclePropertyId.STATIC_EFFECT,
        MbCanKnownVehiclePropertyId.SET_64COLOUR,
        MbCanKnownVehiclePropertyId.MUSICAL_RHYTHM,
        MbCanKnownVehiclePropertyId.ATMO_LIGHT_ASSOCIATE_DRIVING_MODE,
        MbCanKnownVehiclePropertyId.WELCOME_LAMP,
    )

    private val ambientLightSwitchPropertyIds: Set<Int> = setOf(
        MbCanKnownVehiclePropertyId.MUSICAL_RHYTHM,
        MbCanKnownVehiclePropertyId.ATMO_LIGHT_ASSOCIATE_DRIVING_MODE,
        MbCanKnownVehiclePropertyId.WELCOME_LAMP,
    )

    private fun <T> holdLastKnown(flow: MutableStateFlow<T?>, value: T?) {
        if (value != null) {
            flow.value = value
        }
    }

    private val _bcmLowBeamState = MutableStateFlow<Boolean?>(null)
    val bcmLowBeamState: StateFlow<Boolean?> = _bcmLowBeamState.asStateFlow()

    private val _bcmHighBeamState = MutableStateFlow<Boolean?>(null)
    val bcmHighBeamState: StateFlow<Boolean?> = _bcmHighBeamState.asStateFlow()

    private val _bcmWiperStatusState = MutableStateFlow<Int?>(null)
    val bcmWiperStatusState: StateFlow<Int?> = _bcmWiperStatusState.asStateFlow()

    private val _huGearModeState = MutableStateFlow<String?>(null)
    val huGearModeState: StateFlow<String?> = _huGearModeState.asStateFlow()

    private val _huGearRawState = MutableStateFlow<Int?>(null)
    val huGearRawState: StateFlow<Int?> = _huGearRawState.asStateFlow()

    private val _reverseGearSwitchState = MutableStateFlow<Boolean?>(null)
    val reverseGearSwitchState: StateFlow<Boolean?> = _reverseGearSwitchState.asStateFlow()

    private val _reverseGearSwitchRawState = MutableStateFlow<Int?>(null)
    val reverseGearSwitchRawState: StateFlow<Int?> = _reverseGearSwitchRawState.asStateFlow()

    @Volatile
    private var lastLoggedGearSelectionRaw: Int? = null
    @Volatile
    private var lastLoggedCurrentGearRaw: Int? = null
    @Volatile
    private var lastLoggedReverseGearRaw: Int? = null

    fun updateLasModeRaw(raw: Int?) {
        val valid = raw?.takeIf { it in 1..3 }
        if (valid != null) {
            _lasModeRaw.value = valid
        }
    }

    private val stateEngine = MbCanSignalStateEngine(
        steeringFlow = _steeringWheelHeatState,
        wiperMaintenanceFlow = _wiperMaintenanceState,
        parkingRadarFlow = _parkingRadarState,
        windshieldHeatFlow = _frontWindscreenHeatState,
        hvacDefrosterFlow = _hvacDefrosterState,
        hvacAirRecirculationFlow = _hvacAirRecirculationState,
        hvacAcPowerFlow = _hvacAcPowerState,
        hvacAutoStateFlow = _hvacAutoState,
        hvacSyncFlow = _hvacSyncState,
        hvacDefrosterFrontFlow = _hvacDefrosterFrontState,
        wirelessChargingFlow = MutableStateFlow(MbCanBinaryState.Unknown),
        tjaIcaFlow = _tjaIcaState,
        volumeSpeedFlow = _audioVolumeSpeedState,
        frontLeftSeatFlow = _frontLeftSeatModeState,
        frontRightSeatFlow = _frontRightSeatModeState,
        rearLeftSeatFlow = _rearLeftSeatModeState,
        rearRightSeatFlow = _rearRightSeatModeState,
        onBurstRequest = { requestBurstPolling() }
    )

    private data class PushDebugBucket(
        val count: Int,
        val areaId: Int,
        val value: Any?,
    )

    private fun currentUnavailableReason(): String =
        (availability.value as? MbCanAvailability.Unavailable)?.reason ?: "VHAL unavailable"

    private fun permissionDeniedReasonOrNull(): String? {
        return if (carInfoPermissionDenied) {
            "Missing VHAL permission"
        } else {
            null
        }
    }

    internal fun logInfo(message: String) {
        MbCanDiagnostics.log(level = "INFO", tag = LOG_TAG, message = message)
    }

    internal fun logDebug(message: String) {
        MbCanDiagnostics.log(level = "DEBUG", tag = LOG_TAG, message = message)
    }

    internal fun logWarn(message: String) {
        MbCanDiagnostics.log(level = "WARN", tag = LOG_TAG, message = message)
    }

    internal fun logError(message: String) {
        MbCanDiagnostics.log(level = "ERROR", tag = LOG_TAG, message = message)
    }

    internal fun pushRateForPropertyId(propertyId: Int): Float {
        // RPM/speed are continuous signals on many VHAL stacks; 0.0f can suppress callbacks there.
        return when (propertyId) {
            VHAL_ENGINE_RPM_PROPERTY_ID,
            VHAL_CAR_SPEED_PROPERTY_ID,
            VHAL_ENGINE_TEMPERATURE_PROPERTY_ID -> PUSH_RATE_CONTINUOUS
            else -> PUSH_RATE_ON_CHANGE
        }
    }

    internal fun logPropertyConfigOnce(manager: Any, propertyId: Int) {
        synchronized(loggedPropertyConfigs) {
            if (!loggedPropertyConfigs.add(propertyId)) return
        }
        runCatching {
            val getPropertyList = manager.javaClass.methods.firstOrNull {
                it.name == "getPropertyList" && it.parameterCount == 0
            } ?: return@runCatching logWarn("VHAL property config unavailable propertyId=$propertyId (getPropertyList missing)")
            val list = getPropertyList.invoke(manager) as? Iterable<*>
                ?: return@runCatching logWarn("VHAL property config unavailable propertyId=$propertyId (empty property list)")
            val cfg = list.firstOrNull { item ->
                val id = runCatching { item?.javaClass?.getMethod("getPropertyId")?.invoke(item) as? Int }.getOrNull()
                id == propertyId
            } ?: return@runCatching logWarn("VHAL property config not found propertyId=$propertyId")

            fun invokeInt(name: String): Int? =
                runCatching { cfg.javaClass.getMethod(name).invoke(cfg) as? Int }.getOrNull()
            fun invokeFloat(name: String): Float? =
                runCatching { cfg.javaClass.getMethod(name).invoke(cfg) as? Float }.getOrNull()
            fun invokeAreaIds(): String {
                val value = runCatching { cfg.javaClass.getMethod("getAreaIds").invoke(cfg) }.getOrNull()
                return when (value) {
                    is IntArray -> value.joinToString(prefix = "[", postfix = "]")
                    is Array<*> -> value.joinToString(prefix = "[", postfix = "]")
                    else -> "[]"
                }
            }

            val changeMode = invokeInt("getChangeMode")
            val access = invokeInt("getAccess")
            val minRate = invokeFloat("getMinSampleRate")
            val maxRate = invokeFloat("getMaxSampleRate")
            val areaIds = invokeAreaIds()
            logInfo(
                "VHAL property config propertyId=$propertyId changeMode=$changeMode access=$access " +
                    "minRate=$minRate maxRate=$maxRate areaIds=$areaIds"
            )
        }.onFailure {
            logWarn("VHAL property config read failed propertyId=$propertyId error=${it.javaClass.simpleName}: ${it.message}")
        }
    }

    internal fun logReadFailure(propertyId: Int, areaId: Int, throwable: Throwable) {
        val key = "$propertyId:$areaId:${throwable.javaClass.name}:${throwable.message}"
        synchronized(readErrorsLogged) {
            if (!readErrorsLogged.add(key)) return
        }
        val root = (throwable.cause ?: throwable)
        val prefix = if (root is SecurityException) "POSSIBLE_PERMISSION" else "READ_FAILED"
        if (
            root is SecurityException &&
            (
                root.message?.contains(CAR_INFO_PERMISSION) == true ||
                    root.message?.contains(CAR_ENGINE_DETAILED_PERMISSION) == true
                )
        ) {
            carInfoPermissionDenied = true
            _availability.value = MbCanAvailability.Unavailable("Missing VHAL permission: ${root.message}")
        }
        MbCanDiagnostics.log(
            level = "WARN",
            tag = LOG_TAG,
            message = "$prefix propertyId=$propertyId areaId=$areaId " +
                "error=${root.javaClass.simpleName}: ${root.message}"
        )
    }

    internal fun logWriteFailure(propertyId: Int, areaId: Int, value: Int, throwable: Throwable) {
        val key = "$propertyId:$areaId:$value:${throwable.javaClass.name}:${throwable.message}"
        synchronized(writeErrorsLogged) {
            if (!writeErrorsLogged.add(key)) return
        }
        val root = (throwable.cause ?: throwable)
        val prefix = if (root is SecurityException) "POSSIBLE_PERMISSION" else "WRITE_FAILED"
        if (
            root is SecurityException &&
            (
                root.message?.contains(CAR_INFO_PERMISSION) == true ||
                    root.message?.contains(CAR_ENGINE_DETAILED_PERMISSION) == true
                )
        ) {
            carInfoPermissionDenied = true
            _availability.value = MbCanAvailability.Unavailable("Missing VHAL permission: ${root.message}")
        }
        MbCanDiagnostics.log(
            level = "WARN",
            tag = LOG_TAG,
            message = "$prefix propertyId=$propertyId areaId=$areaId value=$value " +
                "error=${root.javaClass.simpleName}: ${root.message}"
        )
    }

    private suspend fun ensureConnected(): MbCanAvailability = lifecycleMutex.withLock {
        if (!vhalPollingEnabled) {
            return@withLock MbCanAvailability.Unavailable("Android 10 VHAL disabled (Android 9)").also {
                _availability.value = it
            }
        }
        val context = AppContextHolder.appContextOrNull
            ?: return@withLock MbCanAvailability.Unavailable("No app context").also {
                val reason = "No app context"
                if (lastAvailabilityReason != reason) {
                    logWarn("Availability: $reason")
                    lastAvailabilityReason = reason
                }
            }
        val existing = bridge
        if (existing != null && availability.value is MbCanAvailability.Available) {
            return@withLock availability.value
        }
        withContext(Dispatchers.IO) {
            val newBridge = CarPropertyBridge(context)
            val result = newBridge.connect()
            _availability.value = result
            if (result is MbCanAvailability.Available) {
                bridge = newBridge
                if (lastAvailabilityReason != "AVAILABLE") {
                    logInfo("Availability: AVAILABLE")
                    lastAvailabilityReason = "AVAILABLE"
                }
            } else {
                newBridge.disconnect()
                val reason = (result as? MbCanAvailability.Unavailable)?.reason ?: "VHAL unavailable"
                if (lastAvailabilityReason != reason) {
                    logWarn("Availability: $reason")
                    lastAvailabilityReason = reason
                }
            }
            result
        }
    }

    suspend fun bind(_scope: CoroutineScope) {
        if (!vhalPollingEnabled) {
            logDebug("bind() skipped: Android 10 VHAL disabled")
            unbind()
            return
        }
        logDebug("bind()")
        carInfoPermissionDenied = false
        ensureConnected()
        restartPolling()
    }

    suspend fun unbind() {
        lifecycleMutex.withLock {
            logDebug("unbind()")
            pendingDebouncedClearJobs.values.forEach { it.cancel() }
            pendingDebouncedClearJobs.clear()
            pollJob?.cancel()
            pollJob = null
            pushCoalesceHandler.removeCallbacks(flushPushStateRunnable)
            pushCoalesceHandler.removeCallbacks(flushPushDebugRunnable)
            synchronized(pendingPushStateLock) {
                pendingPushState.clear()
                pushStateFlushScheduled = false
            }
            synchronized(pendingPushDebugLock) {
                pendingPushDebug.clear()
                pushDebugFlushScheduled = false
            }
            val currentBridge = bridge
            bridge = null
            if (currentBridge != null) {
                withContext(Dispatchers.IO) {
                    currentBridge.disconnect()
                }
            }
            if (!vhalPollingEnabled) {
                _availability.value = MbCanAvailability.Unavailable("Android 10 VHAL disabled (Android 9)")
            }
        }
    }

    suspend fun warmUpAvailabilityForUi() {
        if (!vhalPollingEnabled) return
        logDebug("warmUpAvailabilityForUi()")
        ensureConnected()
    }

    suspend fun setSourceWidgetKeys(sourceId: String, widgetKeys: Set<String>) {
        cancelDebouncedClearSource(sourceId)
        val signals = widgetKeys.mapNotNull { key ->
            widgetKeyToSignalMap[UniversalCanRepository.normalizeWidgetDataKey(key)]
        }.toSet()
        logDebug(
            "setSourceWidgetKeys sourceId=$sourceId widgetKeys=${widgetKeys.joinToString()} " +
                "signals=${signals.joinToString()}"
        )
        sourceMutex.withLock {
            if (signals.isEmpty()) sourceSignals.remove(sourceId) else sourceSignals[sourceId] = signals
        }
        if (vhalPollingEnabled) {
            restartPolling()
        }
    }

    suspend fun setSourceSignals(sourceId: String, signals: Set<MbCanSignal>) {
        cancelDebouncedClearSource(sourceId)
        val changed = sourceMutex.withLock {
            val existing = sourceSignals[sourceId]
            if (signals.isEmpty()) {
                if (existing != null) {
                    sourceSignals.remove(sourceId)
                    true
                } else false
            } else {
                if (existing != signals) {
                    sourceSignals[sourceId] = signals
                    true
                } else false
            }
        }
        if (!changed) return

        logDebug("setSourceSignals sourceId=$sourceId signals=${signals.joinToString()}")
        if (vhalPollingEnabled) {
            restartPolling()
        }
    }

    fun enqueueClearSource(sourceId: String) {
        pendingDebouncedClearJobs.remove(sourceId)?.cancel()
        if (!vhalPollingEnabled) {
            debouncedClearSourceScope.launch {
                sourceMutex.withLock { sourceSignals.remove(sourceId) }
            }
            return
        }
        val job = debouncedClearSourceScope.launch {
            delay(CLEAR_SOURCE_PUSH_DEBOUNCE_MS)
            if (pendingDebouncedClearJobs.remove(sourceId, coroutineContext.job)) {
                logDebug("enqueueClearSource sourceId=$sourceId")
                sourceMutex.withLock { sourceSignals.remove(sourceId) }
                if (vhalPollingEnabled) {
                    restartPolling()
                }
            }
        }
        pendingDebouncedClearJobs[sourceId] = job
    }

    fun widgetConfigsNeedMbCan(dataKeys: Iterable<String>): Boolean {
        return dataKeys.any { raw ->
            UniversalCanRepository.normalizeWidgetDataKey(raw) in widgetKeyToSignalMap
        }
    }

    private suspend fun restartPolling() {
        lifecycleMutex.withLock {
            pollJob?.cancel()
            pollJob = null
            if (!vhalPollingEnabled) {
                syncPushListeners(emptySet())
                logDebug("polling stopped: Android 10 VHAL disabled")
                return
            }
            val interestedSignals = sourceMutex.withLock { sourceSignals.values.flatten().toSet() }
            syncPushListeners(interestedSignals)
            if (interestedSignals.isEmpty()) {
                logDebug("polling stopped: no interested signals")
                return
            }
            logDebug("polling started: signals=${interestedSignals.size} ${interestedSignals.joinToString()}")
            pollJob = scope.launch {
                while (vhalPollingEnabled) {
                    interestedSignals.forEach { signal -> refreshSignal(signal) }
                    val now = vhalNowElapsedMs()
                    val delayMs = if (now < burstUntilMs) BURST_POLL_INTERVAL_MS else NORMAL_POLL_INTERVAL_MS
                    delay(delayMs)
                }
            }
        }
    }

    private fun requestBurstPolling() {
        burstUntilMs = vhalNowElapsedMs() + BURST_DURATION_MS
        logDebug("polling burst requested until=$burstUntilMs")
    }

    private fun signalReadPropertyIds(signal: MbCanSignal): Set<Int> {
        fun resolved(id: Int): Int = FirmwareVehicleJsonMapper.resolveReadPropertyId(id) ?: id
        return when (signal) {
            MbCanSignal.SteeringWheelHeat -> setOf(resolved(MbCanKnownVehiclePropertyId.STEERING_WHEEL_HEAT_SWITCH))
            MbCanSignal.WiperMaintenance -> setOf(resolved(MbCanKnownVehiclePropertyId.WIPER_MAINTENANCE_SWITCH))
            MbCanSignal.ParkingRadar -> setOf(resolved(MbCanKnownVehiclePropertyId.PARKING_RADAR_SWITCH))
            MbCanSignal.FrontWindscreenHeat -> setOf(resolved(MbCanKnownVehiclePropertyId.FRONT_WINDSCREEN_HEAT_SWITCH))
            MbCanSignal.HvacDefroster -> setOf(resolved(MbCanKnownVehiclePropertyId.HVAC_DEFROSTER_SWITCH))
            MbCanSignal.HvacAirRecirculation -> setOf(resolved(MbCanKnownVehiclePropertyId.HVAC_AIR_RECIRCULATION))
            MbCanSignal.HvacAcPower -> setOf(resolved(MbCanKnownVehiclePropertyId.HVAC_POWER))
            MbCanSignal.HvacAutoState -> setOf(resolved(MbCanKnownVehiclePropertyId.HVAC_AUTO_STATE))
            MbCanSignal.HvacSync -> setOf(resolved(MbCanKnownVehiclePropertyId.HVAC_SYNC_SWITCH))
            MbCanSignal.HvacDefrosterFront -> setOf(resolved(MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION))
            MbCanSignal.HvacPm25 -> setOf(resolved(MbCanKnownVehiclePropertyId.HVAC_AQS), resolved(MbCanKnownVehiclePropertyId.HVAC_PM25_MONITORING))
            MbCanSignal.AudioVolume -> setOfNotNull(
                FirmwareVehicleJsonMapper.resolveAudioReadPropertyId(MbCanKnownAudioPropertyId.VOLUME)
            )
            MbCanSignal.AudioVolumeSpeed -> setOfNotNull(
                FirmwareVehicleJsonMapper.resolveAudioReadPropertyId(MbCanKnownAudioPropertyId.VOLUME_SPEED)
            )
            MbCanSignal.AudioSource,
            MbCanSignal.AudioKeyToneVolume,
            MbCanSignal.AudioRadarAlarmVolume,
            MbCanSignal.AudioEqMode,
            MbCanSignal.AudioEqBass,
            MbCanSignal.AudioEqMiddle,
            MbCanSignal.AudioEqTreble,
            MbCanSignal.AudioBalance,
            MbCanSignal.AudioFader -> emptySet()
            MbCanSignal.CarSettingsVehicleParams -> setOf(
                resolved(MbCanKnownVehiclePropertyId.VEHICLE_PROPERTY_EPS_MODE),
                resolved(MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE),
                resolved(MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE_6DCT_WET)
            )
            MbCanSignal.AvhSwitch -> setOf(resolved(MbCanKnownVehiclePropertyId.AVH_SWITCH))
            MbCanSignal.HdcSwitch -> setOf(resolved(MbCanKnownVehiclePropertyId.HDC_SWITCH))
            MbCanSignal.EspOffSwitch -> setOf(resolved(MbCanKnownVehiclePropertyId.ESC_OFF_SWITCH))
            MbCanSignal.LasModeSelection -> setOf(resolved(MbCanKnownVehiclePropertyId.LAS_MODE_SELECTION))
            MbCanSignal.AccTimeGap -> setOf(resolved(MbCanKnownVehiclePropertyId.ACC_TIME_GAP_SET))
            MbCanSignal.HmaSwitch -> setOf(resolved(MbCanKnownVehiclePropertyId.HMA_SWITCH))
            MbCanSignal.Bsd -> setOf(resolved(MbCanKnownVehiclePropertyId.BSD_SWITCH))
            MbCanSignal.Dow -> setOf(resolved(MbCanKnownVehiclePropertyId.DOW_SWITCH))
            MbCanSignal.Fcw -> setOf(resolved(MbCanKnownVehiclePropertyId.FCW_SWITCH))
            MbCanSignal.FcwSensitivity -> setOf(resolved(MbCanKnownVehiclePropertyId.FCW_OPTION))
            MbCanSignal.LdwSensitivity -> setOf(resolved(MbCanKnownVehiclePropertyId.LAS_SENSITIVITY_LEVEL))
            MbCanSignal.SlaSpeedLimit -> setOf(FirmwareVehicleJsonMapper.VHAL_SLA_ON_OFF_STATUS)
            MbCanSignal.AutoLock -> setOf(resolved(MbCanKnownVehiclePropertyId.DOOR_AUTO_LOCK))
            MbCanSignal.AutoUnlock -> setOf(resolved(MbCanKnownVehiclePropertyId.DOOR_IGNOFF_UNLOCK))
            MbCanSignal.FollowMeHome -> setOf(resolved(MbCanKnownVehiclePropertyId.HEADLIGHTS_HOMELIGHT_DELAY))
            MbCanSignal.DriverUnlockMode -> setOf(resolved(MbCanKnownVehiclePropertyId.DRIVER_UNLOCK_MODE))
            MbCanSignal.RemoteLockFeedback -> setOf(resolved(MbCanKnownVehiclePropertyId.DEFENCES_PROMPT))
            MbCanSignal.LightControl -> setOf(resolved(MbCanKnownVehiclePropertyId.LIGHT_CONTROL))
            MbCanSignal.RearFogLight -> setOf(resolved(MbCanKnownVehiclePropertyId.REAR_FOG_LIGHT))
            MbCanSignal.LowBeamHeight -> setOf(resolved(MbCanKnownVehiclePropertyId.HIGHBEAM_ADJUST))
            MbCanSignal.TurnFlashCount -> setOf(resolved(MbCanKnownVehiclePropertyId.TURN_FLASH_COUNT))
            MbCanSignal.AmbientLight -> ambientLightPropertyIds.map { resolved(it) }.toSet()
            MbCanSignal.WiperSensitivity -> setOf(resolved(MbCanKnownVehiclePropertyId.WIPER_SENSITIVITY))
            MbCanSignal.RearWiper -> setOf(resolved(MbCanKnownVehiclePropertyId.REAR_WIPER))
            MbCanSignal.MirrorAutoFold -> setOf(resolved(MbCanKnownVehiclePropertyId.MIRROR_AUTOFOLD))
            MbCanSignal.BodyComfort -> setOf(
                VHAL_SUNSHADE_CMD_STS_PROPERTY_ID,
                VHAL_SUNROOF_CMD_STS_PROPERTY_ID,
                VHAL_FL_WIN_POSITION_PROPERTY_ID,
                VHAL_FR_WIN_POSITION_PROPERTY_ID,
                VHAL_RL_WIN_POSITION_PROPERTY_ID,
                VHAL_RR_WIN_POSITION_PROPERTY_ID,
            )
            MbCanSignal.HvacCustomMode -> setOf(resolved(MbCanKnownVehiclePropertyId.HVAC_CUSTOM))
            MbCanSignal.HvacAcMax -> setOf(resolved(MbCanKnownVehiclePropertyId.HVAC_AC_MAX))
            MbCanSignal.FragranceSwitch,
            MbCanSignal.FragranceSmell,
            MbCanSignal.FragranceConcentration -> emptySet()
            MbCanSignal.FirstBlowing -> setOf(resolved(MbCanKnownVehiclePropertyId.POWER_FIRST_BREATH))
            MbCanSignal.BtReduceFan -> setOf(resolved(MbCanKnownVehiclePropertyId.BT_REDUCED_WIND_SPEED))
            MbCanSignal.AutoVentilation -> setOf(resolved(MbCanKnownVehiclePropertyId.HVAC_VENTILATION_AUTO_SWITCH))
            MbCanSignal.HudSwitch -> setOf(resolved(MbCanKnownVehiclePropertyId.HUD_SWITCH))
            MbCanSignal.HudHeight -> setOf(resolved(MbCanKnownVehiclePropertyId.HUD_HEIGHT))
            MbCanSignal.HudBrightness -> setOf(resolved(MbCanKnownVehiclePropertyId.HUD_BRIGHTNESS))
            MbCanSignal.HudDisplayMode -> setOf(resolved(MbCanKnownVehiclePropertyId.HUD_DISPLAY_MODE))
            MbCanSignal.HudAutoBrightness -> setOf(resolved(MbCanKnownVehiclePropertyId.HUD_AUTO_BRIGHTNESS))
            MbCanSignal.IcmBrightnessMode -> setOf(resolved(MbCanKnownVehiclePropertyId.ICM_BRIGHTNESS_MODE))
            MbCanSignal.IcmManualBrightness -> setOf(resolved(MbCanKnownVehiclePropertyId.ICM_BRIGHTNESS_MANUAL))
            MbCanSignal.OverspeedAlarm -> setOf(resolved(MbCanKnownVehiclePropertyId.OVERSPEED_ALARM_SET))
            MbCanSignal.FrontLeftSeatMode -> setOf(resolved(MbCanKnownVehiclePropertyId.FRONT_LEFT_SEAT_HEAT_VENT_SWITCH))
            MbCanSignal.FrontRightSeatMode -> setOf(resolved(MbCanKnownVehiclePropertyId.FRONT_RIGHT_SEAT_HEAT_VENT_SWITCH))
            MbCanSignal.RearLeftSeatMode -> setOf(resolved(MbCanKnownVehiclePropertyId.REAR_LEFT_SEAT_HEAT_SWITCH))
            MbCanSignal.RearRightSeatMode -> setOf(resolved(MbCanKnownVehiclePropertyId.REAR_RIGHT_SEAT_HEAT_SWITCH))
            MbCanSignal.WirelessChargingSwitch,
            MbCanSignal.WirelessChargingStatus -> emptySet()
            MbCanSignal.TjaIca -> setOf(resolved(MbCanKnownVehiclePropertyId.TJA_ICA))
            MbCanSignal.EngineRpm -> setOf(VHAL_ENGINE_RPM_PROPERTY_ID)
            MbCanSignal.EngineTemperature -> setOf(VHAL_ENGINE_TEMPERATURE_PROPERTY_ID)
            MbCanSignal.CarSpeed -> setOf(VHAL_CAR_SPEED_PROPERTY_ID)
            MbCanSignal.SteeringAngle -> emptySet()
        }
    }

    private fun decodeAvhHdcStatusRaw(raw: Int): MbCanBinaryState = when (raw) {
        1, 2 -> MbCanBinaryState.On
        0 -> MbCanBinaryState.Off
        else -> MbCanBinaryState.Unknown
    }

    private fun decodeVhalZeroIsOn(raw: Int): MbCanBinaryState =
        if (raw == 0) MbCanBinaryState.On else MbCanBinaryState.Off

    private fun applyAmbientLightRaw(logicalId: Int, raw: Int?) {
        val value = AmbientLightDomain.decode(logicalId, raw)
        when (logicalId) {
            MbCanKnownVehiclePropertyId.ATMO_LIGHT_BRIGHT -> holdLastKnown(_atmoLightMode, value)
            MbCanKnownVehiclePropertyId.ATMO_LIGHT_BRIGHTNESS -> holdLastKnown(_atmoLightBrightness, value)
            MbCanKnownVehiclePropertyId.ATMO_LIGHT_COLOR -> holdLastKnown(_atmoLightColor, value)
            MbCanKnownVehiclePropertyId.STATIC_EFFECT -> holdLastKnown(_atmoLightStaticEffect, value)
            MbCanKnownVehiclePropertyId.SET_64COLOUR -> holdLastKnown(_atmoLight64Colour, value)
            MbCanKnownVehiclePropertyId.MUSICAL_RHYTHM -> holdLastKnown(_atmoLightMusicRhythm, value)
            MbCanKnownVehiclePropertyId.ATMO_LIGHT_ASSOCIATE_DRIVING_MODE -> holdLastKnown(_atmoLightDriveModeLink, value)
            MbCanKnownVehiclePropertyId.WELCOME_LAMP -> holdLastKnown(_atmoLightWelcomeLamp, value)
        }
    }

    private fun applyVhalShadeRoofRaw(raw: Int?, roof: Boolean) {
        val value = BodyComfortDomain.sanitizeStatusRaw(raw) ?: return
        _bodyComfortRaw.value = if (roof) {
            _bodyComfortRaw.value.copy(sunroof = value)
        } else {
            _bodyComfortRaw.value.copy(sunshade = value)
        }
    }

    private fun applyVhalWindowRaw(raw: Int?, copyRaw: (BodyComfortRawRead, Int) -> BodyComfortRawRead) {
        val value = raw?.takeIf { it in BodyComfortDomain.WINDOW_A10_STATUS_RANGE } ?: return
        _bodyComfortRaw.value = copyRaw(_bodyComfortRaw.value, value)
    }

    private fun asIntValue(raw: Any?): Int? {
        return when (raw) {
            is Number -> raw.toInt()
            is Boolean -> if (raw) 1 else 0
            else -> null
        }
    }

    private fun decodeEngineRpm(raw: Any?): Float? {
        val numeric = (raw as? Number)?.toFloat() ?: return null
        if (numeric < 0f) return null
        return numeric * VHAL_ENGINE_RPM_SCALE
    }

    private fun decodeEngineTemperature(raw: Any?): Float? {
        val numeric = (raw as? Number)?.toFloat() ?: return null
        return numeric * VHAL_ENGINE_TEMPERATURE_SCALE + VHAL_ENGINE_TEMPERATURE_OFFSET
    }

    private fun decodeCarSpeed(raw: Any?): Float? {
        return (raw as? Number)?.toFloat()?.coerceAtLeast(0f)
    }

    private fun decodeCarSettingsIntZeroToSix(raw: Int?): Int? {
        val value = raw ?: return null
        return if (value in carSettingsZeroToSixRange) value else null
    }

    // For several VHAL read-status properties in stock apps, ON is encoded as 1 and OFF as 2.
    // Keep this decoder local to Android10VhalRepository to avoid affecting mbCAN behavior.
    private fun decodeVhalBinaryOneIsOn(raw: Int): MbCanBinaryState = when (raw) {
        1 -> MbCanBinaryState.On
        // Stock UI checks "==1" for ON; everything else is treated as unchecked/off.
        0, 2 -> MbCanBinaryState.Off
        else -> MbCanBinaryState.Unknown
    }

    private fun decodeVhalBinaryTwoIsOn(raw: Int): MbCanBinaryState = when (raw) {
        2 -> MbCanBinaryState.On
        0, 1 -> MbCanBinaryState.Off
        else -> MbCanBinaryState.Unknown
    }

    private fun isVhalBinaryToggleProperty(propertyId: Int): Boolean = when (propertyId) {
        MbCanKnownVehiclePropertyId.STEERING_WHEEL_HEAT_SWITCH,
        MbCanKnownVehiclePropertyId.WIPER_MAINTENANCE_SWITCH,
        MbCanKnownVehiclePropertyId.PARKING_RADAR_SWITCH,
        MbCanKnownVehiclePropertyId.FRONT_WINDSCREEN_HEAT_SWITCH,
        MbCanKnownVehiclePropertyId.HVAC_DEFROSTER_SWITCH,
        MbCanKnownVehiclePropertyId.HVAC_AIR_RECIRCULATION,
        MbCanKnownVehiclePropertyId.HVAC_POWER,
        MbCanKnownVehiclePropertyId.HVAC_AUTO_STATE,
        MbCanKnownVehiclePropertyId.HVAC_SYNC_SWITCH,
        MbCanKnownVehiclePropertyId.HVAC_AQS,
        MbCanKnownVehiclePropertyId.HVAC_PM25_MONITORING,
        MbCanKnownVehiclePropertyId.TJA_ICA,
        MbCanKnownVehiclePropertyId.AVH_SWITCH,
        MbCanKnownVehiclePropertyId.HDC_SWITCH,
        MbCanKnownVehiclePropertyId.ESC_OFF_SWITCH,
        MbCanKnownVehiclePropertyId.HMA_SWITCH,
        MbCanKnownVehiclePropertyId.BSD_SWITCH,
        MbCanKnownVehiclePropertyId.DOW_SWITCH,
        MbCanKnownVehiclePropertyId.FCW_SWITCH,
        MbCanKnownVehiclePropertyId.ACC_AUTOBRAKE_SW,
        MbCanKnownVehiclePropertyId.SAFE_DISTANCE_WARNING,
        MbCanKnownVehiclePropertyId.DOOR_AUTO_LOCK,
        MbCanKnownVehiclePropertyId.DOOR_IGNOFF_UNLOCK,
        MbCanKnownVehiclePropertyId.REAR_FOG_LIGHT,
        MbCanKnownVehiclePropertyId.REAR_WIPER,
        MbCanKnownVehiclePropertyId.MIRROR_AUTOFOLD,
        MbCanKnownVehiclePropertyId.HVAC_AC_MAX,
        MbCanKnownVehiclePropertyId.POWER_FIRST_BREATH,
        MbCanKnownVehiclePropertyId.BT_REDUCED_WIND_SPEED,
        MbCanKnownVehiclePropertyId.HVAC_VENTILATION_AUTO_SWITCH,
        MbCanKnownVehiclePropertyId.HUD_SWITCH,
        MbCanKnownVehiclePropertyId.HUD_AUTO_BRIGHTNESS -> true
        else -> false
    }

    private fun decodeVhalBinaryReadState(propertyId: Int, raw: Int): MbCanBinaryState = when (propertyId) {
        MbCanKnownVehiclePropertyId.HVAC_AIR_RECIRCULATION ->
            MbCanSignalStateEngine.decodeHvacAirRecirculationRaw(raw)
        MbCanKnownVehiclePropertyId.AVH_SWITCH,
        MbCanKnownVehiclePropertyId.HDC_SWITCH ->
            decodeAvhHdcStatusRaw(raw)
        MbCanKnownVehiclePropertyId.MIRROR_AUTOFOLD,
        MbCanKnownVehiclePropertyId.HVAC_VENTILATION_AUTO_SWITCH ->
            decodeVhalZeroIsOn(raw)
        MbCanKnownVehiclePropertyId.STEERING_WHEEL_HEAT_SWITCH,
        MbCanKnownVehiclePropertyId.WIPER_MAINTENANCE_SWITCH,
        MbCanKnownVehiclePropertyId.ESC_OFF_SWITCH,
        MbCanKnownVehiclePropertyId.HMA_SWITCH,
        MbCanKnownVehiclePropertyId.BSD_SWITCH,
        MbCanKnownVehiclePropertyId.DOW_SWITCH,
        MbCanKnownVehiclePropertyId.FCW_SWITCH,
        MbCanKnownVehiclePropertyId.ACC_AUTOBRAKE_SW,
        MbCanKnownVehiclePropertyId.SAFE_DISTANCE_WARNING,
        MbCanKnownVehiclePropertyId.DOOR_AUTO_LOCK,
        MbCanKnownVehiclePropertyId.DOOR_IGNOFF_UNLOCK,
        MbCanKnownVehiclePropertyId.REAR_FOG_LIGHT,
        MbCanKnownVehiclePropertyId.REAR_WIPER,
        MbCanKnownVehiclePropertyId.HVAC_AC_MAX,
        MbCanKnownVehiclePropertyId.POWER_FIRST_BREATH,
        MbCanKnownVehiclePropertyId.BT_REDUCED_WIND_SPEED,
        MbCanKnownVehiclePropertyId.HUD_SWITCH,
        MbCanKnownVehiclePropertyId.HUD_AUTO_BRIGHTNESS ->
            decodeVhalBinaryOneIsOn(raw)
        MbCanKnownVehiclePropertyId.PARKING_RADAR_SWITCH,
        MbCanKnownVehiclePropertyId.FRONT_WINDSCREEN_HEAT_SWITCH,
        MbCanKnownVehiclePropertyId.HVAC_DEFROSTER_SWITCH,
        MbCanKnownVehiclePropertyId.HVAC_POWER,
        MbCanKnownVehiclePropertyId.HVAC_AUTO_STATE,
        MbCanKnownVehiclePropertyId.HVAC_SYNC_SWITCH,
        MbCanKnownVehiclePropertyId.HVAC_AQS,
        MbCanKnownVehiclePropertyId.HVAC_PM25_MONITORING,
        MbCanKnownVehiclePropertyId.TJA_ICA ->
            decodeVhalBinaryTwoIsOn(raw)
        MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION ->
            MbCanSignalStateEngine.decodeHvacFrontDefrostVhalRaw(raw)
        else -> MbCanBinaryState.Unknown
    }

    private fun encodeVhalBinaryWriteValue(propertyId: Int, targetOn: Boolean): Int? = when (propertyId) {
        // Stock: 1=on, 2=off.
        MbCanKnownVehiclePropertyId.STEERING_WHEEL_HEAT_SWITCH,
        MbCanKnownVehiclePropertyId.WIPER_MAINTENANCE_SWITCH,
        MbCanKnownVehiclePropertyId.AVH_SWITCH,
        MbCanKnownVehiclePropertyId.HDC_SWITCH,
        MbCanKnownVehiclePropertyId.ESC_OFF_SWITCH,
        MbCanKnownVehiclePropertyId.BSD_SWITCH,
        MbCanKnownVehiclePropertyId.DOW_SWITCH,
        MbCanKnownVehiclePropertyId.DOOR_AUTO_LOCK,
        MbCanKnownVehiclePropertyId.DOOR_IGNOFF_UNLOCK,
        MbCanKnownVehiclePropertyId.REAR_FOG_LIGHT,
        MbCanKnownVehiclePropertyId.REAR_WIPER,
        MbCanKnownVehiclePropertyId.MIRROR_AUTOFOLD,
        MbCanKnownVehiclePropertyId.POWER_FIRST_BREATH,
        MbCanKnownVehiclePropertyId.BT_REDUCED_WIND_SPEED,
        MbCanKnownVehiclePropertyId.HVAC_VENTILATION_AUTO_SWITCH,
        MbCanKnownVehiclePropertyId.HUD_SWITCH,
        MbCanKnownVehiclePropertyId.HUD_AUTO_BRIGHTNESS ->
            if (targetOn) 1 else 2
        // Stock: T_0B01_IHU_8_HMAOnOffReq — 1=on, 0=off.
        MbCanKnownVehiclePropertyId.HMA_SWITCH ->
            if (targetOn) 1 else 0
        // Stock: these writes use 2=on, 1=off.
        MbCanKnownVehiclePropertyId.PARKING_RADAR_SWITCH,
        MbCanKnownVehiclePropertyId.FRONT_WINDSCREEN_HEAT_SWITCH,
        MbCanKnownVehiclePropertyId.HVAC_DEFROSTER_SWITCH,
        MbCanKnownVehiclePropertyId.HVAC_POWER,
        MbCanKnownVehiclePropertyId.HVAC_AUTO_STATE,
        MbCanKnownVehiclePropertyId.HVAC_SYNC_SWITCH,
        MbCanKnownVehiclePropertyId.HVAC_AQS,
        MbCanKnownVehiclePropertyId.HVAC_PM25_MONITORING,
        MbCanKnownVehiclePropertyId.HVAC_AC_MAX,
        MbCanKnownVehiclePropertyId.FCW_SWITCH,
        MbCanKnownVehiclePropertyId.ACC_AUTOBRAKE_SW,
        MbCanKnownVehiclePropertyId.SAFE_DISTANCE_WARNING,
        MbCanKnownVehiclePropertyId.TJA_ICA ->
            if (targetOn) 2 else 1
        // Recirculation: 1=inside(recirc on), 2=outside(recirc off).
        MbCanKnownVehiclePropertyId.HVAC_AIR_RECIRCULATION ->
            if (targetOn) MbCanKnownVehiclePropertyId.HVAC_AIR_RECIRCULATION_VALUE_ON
            else MbCanKnownVehiclePropertyId.HVAC_AIR_RECIRCULATION_VALUE_OFF
        else -> null
    }

    private fun encodeVhalSetValue(propertyId: Int, value: Int): Int? {
        if (propertyId in ambientLightSwitchPropertyIds) {
            return value
        }
        val policy = MbCanCommandRegistry.get(propertyId)?.policy
        if (policy is MbCanCommandPolicy.ToggleBinary && isVhalBinaryToggleProperty(propertyId)) {
            val targetOn = when (value) {
                policy.onValue -> true
                policy.offValue -> false
                else -> return null
            }
            return encodeVhalBinaryWriteValue(propertyId, targetOn)
        }
        return when (propertyId) {
            MbCanKnownVehiclePropertyId.HEADLIGHTS_HOMELIGHT_DELAY ->
                FollowMeHomeMode.fromMbCanRaw(value)?.vhalWriteValue
            MbCanKnownVehiclePropertyId.HIGHBEAM_ADJUST ->
                CarSettingsLocksLightsDomain.encodeLowBeamHeightVhal(value)
            MbCanKnownVehiclePropertyId.DEFENCES_PROMPT ->
                CarSettingsLocksLightsDomain.encodeRemoteLockFeedbackVhal(value)
            MbCanKnownVehiclePropertyId.FCW_OPTION ->
                CarSettingsAdasDomain.decodeFcwSensitivityMbCan(value)
                    ?.let(CarSettingsAdasDomain::encodeFcwSensitivityVhal)
            MbCanKnownVehiclePropertyId.LAS_SENSITIVITY_LEVEL ->
                CarSettingsAdasDomain.decodeLdwSensitivityMbCan(value)
                    ?.let(CarSettingsAdasDomain::encodeLdwSensitivityVhal)
            MbCanKnownVehiclePropertyId.ACC_TIME_GAP_SET ->
                value.takeIf { CarSettingsAdasDomain.decodeAccTimeGapRequest(it) != null }
            MbCanKnownVehiclePropertyId.VEHICLE_TSR_SWITCH ->
                when (value) {
                    2 -> 1
                    1, 0 -> 0
                    else -> null
                }
            else -> value
        }
    }

    private fun latestBinaryState(propertyId: Int): MbCanBinaryState = when (propertyId) {
        MbCanKnownVehiclePropertyId.STEERING_WHEEL_HEAT_SWITCH -> _steeringWheelHeatState.value
        MbCanKnownVehiclePropertyId.WIPER_MAINTENANCE_SWITCH -> _wiperMaintenanceState.value
        MbCanKnownVehiclePropertyId.PARKING_RADAR_SWITCH -> _parkingRadarState.value
        MbCanKnownVehiclePropertyId.FRONT_WINDSCREEN_HEAT_SWITCH -> _frontWindscreenHeatState.value
        MbCanKnownVehiclePropertyId.HVAC_DEFROSTER_SWITCH -> _hvacDefrosterState.value
        MbCanKnownVehiclePropertyId.HVAC_AIR_RECIRCULATION -> _hvacAirRecirculationState.value
        MbCanKnownVehiclePropertyId.HVAC_POWER -> _hvacAcPowerState.value
        MbCanKnownVehiclePropertyId.HVAC_AUTO_STATE -> _hvacAutoState.value
        MbCanKnownVehiclePropertyId.HVAC_SYNC_SWITCH -> _hvacSyncState.value
        MbCanKnownVehiclePropertyId.HVAC_AQS,
        MbCanKnownVehiclePropertyId.HVAC_PM25_MONITORING -> _hvacPm25State.value
        MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION -> _hvacDefrosterFrontState.value
        MbCanKnownVehiclePropertyId.TJA_ICA -> _tjaIcaState.value
        MbCanKnownVehiclePropertyId.AVH_SWITCH -> _avhState.value
        MbCanKnownVehiclePropertyId.HDC_SWITCH -> _hdcState.value
        MbCanKnownVehiclePropertyId.ESC_OFF_SWITCH -> _espOffState.value
        MbCanKnownVehiclePropertyId.HMA_SWITCH -> _hmaState.value
        MbCanKnownVehiclePropertyId.BSD_SWITCH -> _bsdState.value
        MbCanKnownVehiclePropertyId.DOW_SWITCH -> _dowState.value
        MbCanKnownVehiclePropertyId.FCW_SWITCH -> _fcwState.value
        MbCanKnownVehiclePropertyId.DOOR_AUTO_LOCK -> _autoLockState.value
        MbCanKnownVehiclePropertyId.DOOR_IGNOFF_UNLOCK -> _autoUnlockState.value
        MbCanKnownVehiclePropertyId.REAR_FOG_LIGHT -> _rearFogState.value
        MbCanKnownVehiclePropertyId.REAR_WIPER -> _rearWiperState.value
        MbCanKnownVehiclePropertyId.MIRROR_AUTOFOLD -> _mirrorAutoFoldState.value
        MbCanKnownVehiclePropertyId.HVAC_AC_MAX -> _hvacAcMaxState.value
        MbCanKnownVehiclePropertyId.POWER_FIRST_BREATH -> _firstBlowingState.value
        MbCanKnownVehiclePropertyId.BT_REDUCED_WIND_SPEED -> _btReduceFanState.value
        MbCanKnownVehiclePropertyId.HVAC_VENTILATION_AUTO_SWITCH -> _autoVentilationState.value
        MbCanKnownVehiclePropertyId.HUD_SWITCH -> _hudSwitchState.value
        MbCanKnownVehiclePropertyId.HUD_AUTO_BRIGHTNESS -> _hudAutoBrightnessState.value
        else -> MbCanBinaryState.Unknown
    }

    private fun readNumericProperty(propertyId: Int): Float? {
        val asInt = bridge?.getIntProperty(propertyId)
        if (asInt != null) return asInt.toFloat()
        return bridge?.getFloatProperty(propertyId)
    }

    private val pushAudioPropertyIdToCanonical: Map<Int, Int> by lazy {
        val map = HashMap<Int, Int>(4)
        FirmwareVehicleJsonMapper.resolveAudioReadPropertyId(MbCanKnownAudioPropertyId.VOLUME)
            ?.let { map[it] = MbCanKnownAudioPropertyId.VOLUME }
        FirmwareVehicleJsonMapper.resolveAudioReadPropertyId(MbCanKnownAudioPropertyId.VOLUME_SPEED)
            ?.let { map[it] = MbCanKnownAudioPropertyId.VOLUME_SPEED }
        map
    }

    private val pushPropertyIdToCanonical: Map<Int, Int> by lazy {
        val map = HashMap<Int, Int>(64)
        fun register(canonicalId: Int) {
            val resolved = FirmwareVehicleJsonMapper.resolveReadPropertyId(canonicalId) ?: canonicalId
            map[resolved] = canonicalId
        }
        register(MbCanKnownVehiclePropertyId.STEERING_WHEEL_HEAT_SWITCH)
        register(MbCanKnownVehiclePropertyId.WIPER_MAINTENANCE_SWITCH)
        register(MbCanKnownVehiclePropertyId.PARKING_RADAR_SWITCH)
        register(MbCanKnownVehiclePropertyId.FRONT_WINDSCREEN_HEAT_SWITCH)
        register(MbCanKnownVehiclePropertyId.HVAC_DEFROSTER_SWITCH)
        register(MbCanKnownVehiclePropertyId.HVAC_AIR_RECIRCULATION)
        register(MbCanKnownVehiclePropertyId.HVAC_POWER)
        register(MbCanKnownVehiclePropertyId.HVAC_AUTO_STATE)
        register(MbCanKnownVehiclePropertyId.HVAC_SYNC_SWITCH)
        register(MbCanKnownVehiclePropertyId.HVAC_AQS)
        register(MbCanKnownVehiclePropertyId.HVAC_PM25_MONITORING)
        register(MbCanKnownVehiclePropertyId.HVAC_FAN_SPEED)
        register(MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION)
        register(MbCanKnownVehiclePropertyId.HVAC_CUSTOM)
        register(MbCanKnownVehiclePropertyId.HVAC_AC_MAX)
        register(MbCanKnownVehiclePropertyId.POWER_FIRST_BREATH)
        register(MbCanKnownVehiclePropertyId.BT_REDUCED_WIND_SPEED)
        register(MbCanKnownVehiclePropertyId.HVAC_VENTILATION_AUTO_SWITCH)
        register(MbCanKnownVehiclePropertyId.TJA_ICA)
        register(MbCanKnownVehiclePropertyId.LAS_MODE_SELECTION)
        register(MbCanKnownVehiclePropertyId.AVH_SWITCH)
        register(MbCanKnownVehiclePropertyId.HDC_SWITCH)
        register(MbCanKnownVehiclePropertyId.ESC_OFF_SWITCH)
        register(MbCanKnownVehiclePropertyId.ACC_TIME_GAP_SET)
        register(MbCanKnownVehiclePropertyId.HMA_SWITCH)
        register(MbCanKnownVehiclePropertyId.BSD_SWITCH)
        register(MbCanKnownVehiclePropertyId.DOW_SWITCH)
        register(MbCanKnownVehiclePropertyId.FCW_SWITCH)
        register(MbCanKnownVehiclePropertyId.FCW_OPTION)
        register(MbCanKnownVehiclePropertyId.LAS_SENSITIVITY_LEVEL)
        register(MbCanKnownVehiclePropertyId.VEHICLE_TSR_SWITCH)
        register(MbCanKnownVehiclePropertyId.DOOR_AUTO_LOCK)
        register(MbCanKnownVehiclePropertyId.DOOR_IGNOFF_UNLOCK)
        register(MbCanKnownVehiclePropertyId.HEADLIGHTS_HOMELIGHT_DELAY)
        register(MbCanKnownVehiclePropertyId.DRIVER_UNLOCK_MODE)
        register(MbCanKnownVehiclePropertyId.DEFENCES_PROMPT)
        register(MbCanKnownVehiclePropertyId.LIGHT_CONTROL)
        register(MbCanKnownVehiclePropertyId.REAR_FOG_LIGHT)
        register(MbCanKnownVehiclePropertyId.HIGHBEAM_ADJUST)
        register(MbCanKnownVehiclePropertyId.TURN_FLASH_COUNT)
        register(MbCanKnownVehiclePropertyId.WIPER_SENSITIVITY)
        register(MbCanKnownVehiclePropertyId.REAR_WIPER)
        register(MbCanKnownVehiclePropertyId.MIRROR_AUTOFOLD)
        register(MbCanKnownVehiclePropertyId.HUD_SWITCH)
        register(MbCanKnownVehiclePropertyId.HUD_HEIGHT)
        register(MbCanKnownVehiclePropertyId.HUD_BRIGHTNESS)
        register(MbCanKnownVehiclePropertyId.HUD_DISPLAY_MODE)
        register(MbCanKnownVehiclePropertyId.HUD_AUTO_BRIGHTNESS)
        register(MbCanKnownVehiclePropertyId.ICM_BRIGHTNESS_MODE)
        register(MbCanKnownVehiclePropertyId.ICM_BRIGHTNESS_MANUAL)
        register(MbCanKnownVehiclePropertyId.OVERSPEED_ALARM_SET)
        ambientLightPropertyIds.forEach(::register)
        register(MbCanKnownVehiclePropertyId.VEHICLE_PROPERTY_EPS_MODE)
        register(MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE)
        register(MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE_6DCT_WET)
        register(MbCanKnownVehiclePropertyId.FRONT_LEFT_SEAT_HEAT_VENT_SWITCH)
        register(MbCanKnownVehiclePropertyId.FRONT_RIGHT_SEAT_HEAT_VENT_SWITCH)
        register(MbCanKnownVehiclePropertyId.REAR_LEFT_SEAT_HEAT_SWITCH)
        register(MbCanKnownVehiclePropertyId.REAR_RIGHT_SEAT_HEAT_SWITCH)
        map
    }

    private suspend fun applyPushPropertyUpdate(propertyId: Int, rawValue: Any?) {
        when (propertyId) {
            VHAL_ENGINE_RPM_PROPERTY_ID -> {
                _engineRpmState.value = decodeEngineRpm(rawValue)
                return
            }
            VHAL_ENGINE_TEMPERATURE_PROPERTY_ID -> {
                _engineTemperatureState.value = decodeEngineTemperature(rawValue)
                return
            }
            VHAL_CAR_SPEED_PROPERTY_ID -> {
                val newSpeed = decodeCarSpeed(rawValue)
                val current = _carSpeedState.value
                if (current == null || newSpeed == null || kotlin.math.abs(current - newSpeed) >= 0.5f || (newSpeed == 0f && current != 0f)) {
                    _carSpeedState.value = newSpeed
                }
                return
            }
            VHAL_REVERSE_GEAR_SWITCH -> {
                applyVhalReverseGearSwitchRaw(asIntValue(rawValue), source = "push")
                return
            }
            VHAL_GEAR_SELECTION -> {
                applyVhalGearRaw(asIntValue(rawValue), isSelection = true, source = "push")
                return
            }
            VHAL_CURRENT_GEAR -> {
                applyVhalGearRaw(asIntValue(rawValue), isSelection = false, source = "push")
                return
            }
            VHAL_SUNSHADE_CMD_STS_PROPERTY_ID -> {
                applyVhalShadeRoofRaw(asIntValue(rawValue), roof = false)
                return
            }
            VHAL_SUNROOF_CMD_STS_PROPERTY_ID -> {
                applyVhalShadeRoofRaw(asIntValue(rawValue), roof = true)
                return
            }
            VHAL_FL_WIN_POSITION_PROPERTY_ID -> {
                applyVhalWindowRaw(asIntValue(rawValue)) { prev, v -> prev.copy(windowFl = v) }
                return
            }
            VHAL_FR_WIN_POSITION_PROPERTY_ID -> {
                applyVhalWindowRaw(asIntValue(rawValue)) { prev, v -> prev.copy(windowFr = v) }
                return
            }
            VHAL_RL_WIN_POSITION_PROPERTY_ID -> {
                applyVhalWindowRaw(asIntValue(rawValue)) { prev, v -> prev.copy(windowRl = v) }
                return
            }
            VHAL_RR_WIN_POSITION_PROPERTY_ID -> {
                applyVhalWindowRaw(asIntValue(rawValue)) { prev, v -> prev.copy(windowRr = v) }
                return
            }
        }
        val raw = asIntValue(rawValue)
        pushAudioPropertyIdToCanonical[propertyId]?.let { audioCanonicalId ->
            when (audioCanonicalId) {
                MbCanKnownAudioPropertyId.VOLUME -> raw?.let {
                    _audioVolumeState.value = it.coerceAtLeast(0)
                    if (it > 0) _audioVolumeLastNonZeroInSession.value = it
                }
                MbCanKnownAudioPropertyId.VOLUME_SPEED -> raw?.let {
                    holdLastKnown(_audioVolumeSpeedModeState, CarSettingsAudioDomain.decodeVolumeSpeedVhal(it))
                    stateEngine.applyVolumeSpeedCandidate(MbCanSignalStateEngine.decodeVolumeSpeedRaw(it))
                }
            }
            return
        }
        val canonicalId = pushPropertyIdToCanonical[propertyId] ?: return
        when (canonicalId) {
            MbCanKnownVehiclePropertyId.STEERING_WHEEL_HEAT_SWITCH ->
                raw?.let { stateEngine.applySteeringCandidate(decodeVhalBinaryOneIsOn(it)) }
            MbCanKnownVehiclePropertyId.WIPER_MAINTENANCE_SWITCH ->
                raw?.let { stateEngine.applyWiperMaintenanceCandidate(decodeVhalBinaryOneIsOn(it)) }
            MbCanKnownVehiclePropertyId.PARKING_RADAR_SWITCH ->
                raw?.let { stateEngine.applyParkingRadarCandidate(decodeVhalBinaryTwoIsOn(it)) }
            MbCanKnownVehiclePropertyId.FRONT_WINDSCREEN_HEAT_SWITCH ->
                raw?.let { stateEngine.applyWindshieldHeatCandidate(decodeVhalBinaryTwoIsOn(it)) }
            MbCanKnownVehiclePropertyId.HVAC_DEFROSTER_SWITCH ->
                raw?.let { stateEngine.applyHvacDefrosterCandidate(decodeVhalBinaryTwoIsOn(it)) }
            MbCanKnownVehiclePropertyId.HVAC_AIR_RECIRCULATION ->
                raw?.let { stateEngine.applyHvacAirRecirculationCandidate(MbCanSignalStateEngine.decodeHvacAirRecirculationRaw(it)) }
            MbCanKnownVehiclePropertyId.HVAC_POWER ->
                raw?.let { stateEngine.applyHvacAcPowerCandidate(decodeVhalBinaryTwoIsOn(it)) }
            MbCanKnownVehiclePropertyId.HVAC_AUTO_STATE ->
                raw?.let { stateEngine.applyHvacAutoStateCandidate(decodeVhalBinaryTwoIsOn(it)) }
            MbCanKnownVehiclePropertyId.HVAC_SYNC_SWITCH ->
                raw?.let { stateEngine.applyHvacSyncCandidate(decodeVhalBinaryTwoIsOn(it)) }
            MbCanKnownVehiclePropertyId.HVAC_AQS,
            MbCanKnownVehiclePropertyId.HVAC_PM25_MONITORING ->
                raw?.let {
                    val decoded = if (it == 2) MbCanBinaryState.On else if (it == 1) MbCanBinaryState.Off else MbCanBinaryState.Unknown
                    _hvacPm25State.value = decoded
                }
            MbCanKnownVehiclePropertyId.HVAC_FAN_SPEED ->
                raw?.let { UniversalCanRepository.updateHvacFanSpeedRaw(it) }
            MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION ->
                raw?.let {
                    UniversalCanRepository.updateHvacFanDirectionRaw(it)
                    stateEngine.applyHvacDefrosterFrontCandidate(
                        MbCanSignalStateEngine.decodeHvacFrontDefrostVhalRaw(it)
                    )
                }
            MbCanKnownVehiclePropertyId.HVAC_CUSTOM ->
                holdLastKnown(_hvacCustomMode, raw?.let(HvacCustomMode::fromVhalRaw))
            MbCanKnownVehiclePropertyId.HVAC_AC_MAX ->
                raw?.let { _hvacAcMaxState.value = decodeVhalBinaryOneIsOn(it) }
            MbCanKnownVehiclePropertyId.POWER_FIRST_BREATH ->
                raw?.let { _firstBlowingState.value = decodeVhalBinaryOneIsOn(it) }
            MbCanKnownVehiclePropertyId.BT_REDUCED_WIND_SPEED ->
                raw?.let { _btReduceFanState.value = decodeVhalBinaryOneIsOn(it) }
            MbCanKnownVehiclePropertyId.HVAC_VENTILATION_AUTO_SWITCH ->
                raw?.let { _autoVentilationState.value = decodeVhalZeroIsOn(it) }
            MbCanKnownVehiclePropertyId.TJA_ICA ->
                raw?.let { stateEngine.applyTjaIcaCandidate(decodeVhalBinaryTwoIsOn(it)) }
            MbCanKnownVehiclePropertyId.LAS_MODE_SELECTION ->
                raw?.let { updateLasModeRaw(it) }
            MbCanKnownVehiclePropertyId.AVH_SWITCH ->
                raw?.let { _avhState.value = decodeAvhHdcStatusRaw(it) }
            MbCanKnownVehiclePropertyId.HDC_SWITCH ->
                raw?.let { _hdcState.value = decodeAvhHdcStatusRaw(it) }
            MbCanKnownVehiclePropertyId.ESC_OFF_SWITCH ->
                raw?.let { _espOffState.value = decodeVhalBinaryOneIsOn(it) }
            MbCanKnownVehiclePropertyId.ACC_TIME_GAP_SET ->
                holdLastKnown(_accTimeGap, raw?.let(CarSettingsAdasDomain::decodeAccTimeGapStatus))
            MbCanKnownVehiclePropertyId.HMA_SWITCH ->
                raw?.let { _hmaState.value = decodeVhalBinaryOneIsOn(it) }
            MbCanKnownVehiclePropertyId.BSD_SWITCH ->
                raw?.let { _bsdState.value = decodeVhalBinaryOneIsOn(it) }
            MbCanKnownVehiclePropertyId.DOW_SWITCH ->
                raw?.let { _dowState.value = decodeVhalBinaryOneIsOn(it) }
            MbCanKnownVehiclePropertyId.FCW_SWITCH ->
                raw?.let { _fcwState.value = decodeVhalBinaryOneIsOn(it) }
            MbCanKnownVehiclePropertyId.FCW_OPTION ->
                holdLastKnown(_fcwSensitivity, raw?.let(CarSettingsAdasDomain::decodeFcwSensitivityVhal))
            MbCanKnownVehiclePropertyId.LAS_SENSITIVITY_LEVEL ->
                holdLastKnown(_ldwSensitivity, raw?.let(CarSettingsAdasDomain::decodeLdwSensitivityVhal))
            MbCanKnownVehiclePropertyId.VEHICLE_TSR_SWITCH ->
                raw?.let { _slaOnOffState.value = SlaSpeedLimitDomain.decodeSlaOnOffVhalRaw(it) }
            MbCanKnownVehiclePropertyId.DOOR_AUTO_LOCK ->
                raw?.let { _autoLockState.value = decodeVhalBinaryOneIsOn(it) }
            MbCanKnownVehiclePropertyId.DOOR_IGNOFF_UNLOCK ->
                raw?.let { _autoUnlockState.value = decodeVhalBinaryOneIsOn(it) }
            MbCanKnownVehiclePropertyId.HEADLIGHTS_HOMELIGHT_DELAY ->
                holdLastKnown(_followMeHomeMode, raw?.let(FollowMeHomeMode::fromVhalRaw))
            MbCanKnownVehiclePropertyId.DRIVER_UNLOCK_MODE ->
                holdLastKnown(_driverUnlockMode, raw?.takeIf { it in 1..2 })
            MbCanKnownVehiclePropertyId.DEFENCES_PROMPT ->
                holdLastKnown(_remoteLockFeedback, raw?.let(CarSettingsLocksLightsDomain::decodeRemoteLockFeedbackVhal))
            MbCanKnownVehiclePropertyId.LIGHT_CONTROL ->
                holdLastKnown(_headlightModeRaw, raw?.takeIf { it in 1..4 })
            MbCanKnownVehiclePropertyId.REAR_FOG_LIGHT ->
                raw?.let { _rearFogState.value = decodeVhalBinaryOneIsOn(it) }
            MbCanKnownVehiclePropertyId.HIGHBEAM_ADJUST ->
                holdLastKnown(_lowBeamHeight, raw?.let(CarSettingsLocksLightsDomain::decodeLowBeamHeightVhal))
            MbCanKnownVehiclePropertyId.TURN_FLASH_COUNT ->
                holdLastKnown(_turnFlashCount, raw?.let(CarSettingsLocksLightsDomain::decodeTurnFlashCountVhal))
            MbCanKnownVehiclePropertyId.WIPER_SENSITIVITY ->
                holdLastKnown(_wiperSensitivity, raw?.takeIf { it in 1..4 })
            MbCanKnownVehiclePropertyId.REAR_WIPER ->
                raw?.let { _rearWiperState.value = decodeVhalBinaryOneIsOn(it) }
            MbCanKnownVehiclePropertyId.MIRROR_AUTOFOLD ->
                raw?.let { _mirrorAutoFoldState.value = decodeVhalZeroIsOn(it) }
            MbCanKnownVehiclePropertyId.HUD_SWITCH ->
                raw?.let { _hudSwitchState.value = decodeVhalBinaryOneIsOn(it) }
            MbCanKnownVehiclePropertyId.HUD_HEIGHT ->
                holdLastKnown(_hudHeight, raw?.takeIf { it in 1..10 })
            MbCanKnownVehiclePropertyId.HUD_BRIGHTNESS ->
                holdLastKnown(_hudBrightness, raw?.takeIf { it in 1..10 })
            MbCanKnownVehiclePropertyId.HUD_DISPLAY_MODE ->
                holdLastKnown(_hudDisplayMode, raw?.takeIf { it in 1..2 })
            MbCanKnownVehiclePropertyId.HUD_AUTO_BRIGHTNESS ->
                raw?.let { _hudAutoBrightnessState.value = decodeVhalBinaryOneIsOn(it) }
            MbCanKnownVehiclePropertyId.ICM_BRIGHTNESS_MODE ->
                holdLastKnown(_icmBrightnessMode, raw?.takeIf { it in 0..1 })
            MbCanKnownVehiclePropertyId.ICM_BRIGHTNESS_MANUAL ->
                holdLastKnown(_icmManualBrightness, raw?.takeIf { it in 1..10 })
            MbCanKnownVehiclePropertyId.OVERSPEED_ALARM_SET ->
                holdLastKnown(_overspeedAlarmKmh, raw?.let(CarSettingsHudDomain::decodeOverspeedKmh))
            MbCanKnownVehiclePropertyId.ATMO_LIGHT_BRIGHT,
            MbCanKnownVehiclePropertyId.ATMO_LIGHT_BRIGHTNESS,
            MbCanKnownVehiclePropertyId.ATMO_LIGHT_COLOR,
            MbCanKnownVehiclePropertyId.STATIC_EFFECT,
            MbCanKnownVehiclePropertyId.SET_64COLOUR,
            MbCanKnownVehiclePropertyId.MUSICAL_RHYTHM,
            MbCanKnownVehiclePropertyId.ATMO_LIGHT_ASSOCIATE_DRIVING_MODE,
            MbCanKnownVehiclePropertyId.WELCOME_LAMP ->
                applyAmbientLightRaw(canonicalId, raw)
            MbCanKnownVehiclePropertyId.VEHICLE_PROPERTY_EPS_MODE ->
                holdLastKnown(_carSettingsEpsMode, decodeCarSettingsIntZeroToSix(raw))
            MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE ->
                holdLastKnown(_carSettingsDriveMode, decodeCarSettingsIntZeroToSix(raw))
            MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE_6DCT_WET ->
                holdLastKnown(_carSettingsDriveMode6dctWet, decodeCarSettingsIntZeroToSix(raw))
            MbCanKnownVehiclePropertyId.FRONT_LEFT_SEAT_HEAT_VENT_SWITCH ->
                raw?.let { stateEngine.applySeatCandidate(MbCanSeatSlot.FrontLeft, MbCanSignalStateEngine.decodeSeatModeRaw(it)) }
            MbCanKnownVehiclePropertyId.FRONT_RIGHT_SEAT_HEAT_VENT_SWITCH ->
                raw?.let { stateEngine.applySeatCandidate(MbCanSeatSlot.FrontRight, MbCanSignalStateEngine.decodeSeatModeRaw(it)) }
            MbCanKnownVehiclePropertyId.REAR_LEFT_SEAT_HEAT_SWITCH ->
                raw?.let { stateEngine.applySeatCandidate(MbCanSeatSlot.RearLeft, MbCanSignalStateEngine.decodeRearSeatHeatRaw(it)) }
            MbCanKnownVehiclePropertyId.REAR_RIGHT_SEAT_HEAT_SWITCH ->
                raw?.let { stateEngine.applySeatCandidate(MbCanSeatSlot.RearRight, MbCanSignalStateEngine.decodeRearSeatHeatRaw(it)) }
        }
    }

    private suspend fun syncPushListeners(interestedSignals: Set<MbCanSignal>) {
        val localBridge = bridge ?: return
        val interestedPropertyIds = interestedSignals.flatMapTo(mutableSetOf()) { signalReadPropertyIds(it) }
        localBridge.setPushCallbacks(
            onChange = { propertyId, areaId, value ->
                enqueuePushOnChange(propertyId = propertyId, areaId = areaId, value = value)
            },
            onError = { propertyId, areaId ->
                logWarn("VHAL push onError propertyId=$propertyId areaId=$areaId")
            }
        )
        withContext(Dispatchers.IO) {
            localBridge.syncPushSubscriptions(interestedPropertyIds)
        }
    }

    private fun enqueuePushOnChange(propertyId: Int, areaId: Int, value: Any?) {
        synchronized(pendingPushStateLock) {
            pendingPushState[propertyId] = value
            if (!pushStateFlushScheduled) {
                pushStateFlushScheduled = true
                pushCoalesceHandler.postDelayed(flushPushStateRunnable, PUSH_STATE_COALESCE_MS)
            }
        }
        synchronized(pendingPushDebugLock) {
            val prev = pendingPushDebug[propertyId]
            pendingPushDebug[propertyId] = PushDebugBucket(
                count = (prev?.count ?: 0) + 1,
                areaId = areaId,
                value = value
            )
            if (!pushDebugFlushScheduled) {
                pushDebugFlushScheduled = true
                pushCoalesceHandler.postDelayed(flushPushDebugRunnable, PUSH_DEBUG_LOG_COALESCE_MS)
            }
        }
    }

    private fun flushPendingPushState() {
        val snapshot = synchronized(pendingPushStateLock) {
            pushStateFlushScheduled = false
            if (pendingPushState.isEmpty()) return
            pendingPushState.toMap().also { pendingPushState.clear() }
        }
        scope.launch(stateApplyDispatcher) {
            snapshot.forEach { (propertyId, value) ->
                applyPushPropertyUpdate(propertyId, value)
            }
        }
    }

    private fun flushPendingPushDebug() {
        val snapshot = synchronized(pendingPushDebugLock) {
            pushDebugFlushScheduled = false
            if (pendingPushDebug.isEmpty()) return
            pendingPushDebug.toMap().also { pendingPushDebug.clear() }
        }
        val body = snapshot.entries.joinToString("; ") { (propertyId, bucket) ->
            "propertyId=$propertyId count=${bucket.count} areaId=${bucket.areaId} " +
                "last=${bucket.value} type=${bucket.value?.javaClass?.simpleName ?: "null"}"
        }
        logDebug("VHAL push coalesced[$body]")
    }

    private suspend fun applySignalUnavailable(signal: MbCanSignal, reason: String) {
        withContext(stateApplyDispatcher) {
            when (signal) {
                MbCanSignal.SteeringWheelHeat -> stateEngine.applySteeringCandidate(MbCanBinaryState.Unavailable(reason))
                MbCanSignal.WiperMaintenance -> stateEngine.applyWiperMaintenanceCandidate(MbCanBinaryState.Unavailable(reason))
                MbCanSignal.ParkingRadar -> stateEngine.applyParkingRadarCandidate(MbCanBinaryState.Unavailable(reason))
                MbCanSignal.FrontWindscreenHeat -> stateEngine.applyWindshieldHeatCandidate(MbCanBinaryState.Unavailable(reason))
                MbCanSignal.HvacDefroster -> stateEngine.applyHvacDefrosterCandidate(MbCanBinaryState.Unavailable(reason))
                MbCanSignal.HvacAirRecirculation -> stateEngine.applyHvacAirRecirculationCandidate(MbCanBinaryState.Unavailable(reason))
                MbCanSignal.HvacAcPower -> stateEngine.applyHvacAcPowerCandidate(MbCanBinaryState.Unavailable(reason))
                MbCanSignal.HvacAutoState -> stateEngine.applyHvacAutoStateCandidate(MbCanBinaryState.Unavailable(reason))
                MbCanSignal.HvacSync -> stateEngine.applyHvacSyncCandidate(MbCanBinaryState.Unavailable(reason))
                MbCanSignal.HvacDefrosterFront -> stateEngine.applyHvacDefrosterFrontCandidate(MbCanBinaryState.Unavailable(reason))
                MbCanSignal.HvacPm25 -> _hvacPm25State.value = MbCanBinaryState.Unavailable(reason)
                MbCanSignal.AudioVolumeSpeed -> {
                    _audioVolumeSpeedModeState.value = null
                    stateEngine.applyVolumeSpeedCandidate(MbCanBinaryState.Unavailable(reason))
                }
                MbCanSignal.FrontLeftSeatMode ->
                    stateEngine.applySeatCandidate(MbCanSeatSlot.FrontLeft, MbCanSeatModeState.Unavailable(reason))
                MbCanSignal.FrontRightSeatMode ->
                    stateEngine.applySeatCandidate(MbCanSeatSlot.FrontRight, MbCanSeatModeState.Unavailable(reason))
                MbCanSignal.RearLeftSeatMode ->
                    stateEngine.applySeatCandidate(MbCanSeatSlot.RearLeft, MbCanSeatModeState.Unavailable(reason))
                MbCanSignal.RearRightSeatMode ->
                    stateEngine.applySeatCandidate(MbCanSeatSlot.RearRight, MbCanSeatModeState.Unavailable(reason))
                MbCanSignal.AudioVolume -> _audioVolumeState.value = null
                MbCanSignal.EngineRpm -> _engineRpmState.value = null
                MbCanSignal.EngineTemperature -> _engineTemperatureState.value = null
                MbCanSignal.CarSpeed -> _carSpeedState.value = null
                MbCanSignal.CarSettingsVehicleParams -> {
                    _carSettingsEpsMode.value = null
                    _carSettingsDriveMode.value = null
                    _carSettingsDriveMode6dctWet.value = null
                }
                MbCanSignal.WirelessChargingSwitch,
                MbCanSignal.WirelessChargingStatus -> Unit
                MbCanSignal.TjaIca -> stateEngine.applyTjaIcaCandidate(MbCanBinaryState.Unavailable(reason))
                MbCanSignal.SteeringAngle -> Unit
                MbCanSignal.AvhSwitch -> _avhState.value = MbCanBinaryState.Unavailable(reason)
                MbCanSignal.HdcSwitch -> _hdcState.value = MbCanBinaryState.Unavailable(reason)
                MbCanSignal.EspOffSwitch -> _espOffState.value = MbCanBinaryState.Unavailable(reason)
                MbCanSignal.HmaSwitch -> _hmaState.value = MbCanBinaryState.Unavailable(reason)
                MbCanSignal.Bsd -> _bsdState.value = MbCanBinaryState.Unavailable(reason)
                MbCanSignal.Dow -> _dowState.value = MbCanBinaryState.Unavailable(reason)
                MbCanSignal.Fcw -> _fcwState.value = MbCanBinaryState.Unavailable(reason)
                MbCanSignal.SlaSpeedLimit -> _slaOnOffState.value = MbCanBinaryState.Unavailable(reason)
                MbCanSignal.AutoLock -> _autoLockState.value = MbCanBinaryState.Unavailable(reason)
                MbCanSignal.AutoUnlock -> _autoUnlockState.value = MbCanBinaryState.Unavailable(reason)
                MbCanSignal.RearFogLight -> _rearFogState.value = MbCanBinaryState.Unavailable(reason)
                MbCanSignal.RearWiper -> _rearWiperState.value = MbCanBinaryState.Unavailable(reason)
                MbCanSignal.MirrorAutoFold -> _mirrorAutoFoldState.value = MbCanBinaryState.Unavailable(reason)
                MbCanSignal.HvacAcMax -> _hvacAcMaxState.value = MbCanBinaryState.Unavailable(reason)
                MbCanSignal.FirstBlowing -> _firstBlowingState.value = MbCanBinaryState.Unavailable(reason)
                MbCanSignal.BtReduceFan -> _btReduceFanState.value = MbCanBinaryState.Unavailable(reason)
                MbCanSignal.AutoVentilation -> _autoVentilationState.value = MbCanBinaryState.Unavailable(reason)
                MbCanSignal.HudSwitch -> _hudSwitchState.value = MbCanBinaryState.Unavailable(reason)
                MbCanSignal.HudAutoBrightness -> _hudAutoBrightnessState.value = MbCanBinaryState.Unavailable(reason)
                MbCanSignal.AudioSource,
                MbCanSignal.AudioKeyToneVolume,
                MbCanSignal.AudioRadarAlarmVolume,
                MbCanSignal.AudioEqMode,
                MbCanSignal.AudioEqBass,
                MbCanSignal.AudioEqMiddle,
                MbCanSignal.AudioEqTreble,
                MbCanSignal.AudioBalance,
                MbCanSignal.AudioFader,
                MbCanSignal.LasModeSelection,
                MbCanSignal.AccTimeGap,
                MbCanSignal.FcwSensitivity,
                MbCanSignal.LdwSensitivity,
                MbCanSignal.FollowMeHome,
                MbCanSignal.DriverUnlockMode,
                MbCanSignal.RemoteLockFeedback,
                MbCanSignal.LightControl,
                MbCanSignal.LowBeamHeight,
                MbCanSignal.TurnFlashCount,
                MbCanSignal.AmbientLight,
                MbCanSignal.WiperSensitivity,
                MbCanSignal.BodyComfort,
                MbCanSignal.HvacCustomMode,
                MbCanSignal.FragranceSwitch,
                MbCanSignal.FragranceSmell,
                MbCanSignal.FragranceConcentration,
                MbCanSignal.HudHeight,
                MbCanSignal.HudBrightness,
                MbCanSignal.HudDisplayMode,
                MbCanSignal.IcmBrightnessMode,
                MbCanSignal.IcmManualBrightness,
                MbCanSignal.OverspeedAlarm -> Unit
            }
        }
    }

    suspend fun refreshSignalsNow(signals: Collection<MbCanSignal>) {
        if (!vhalPollingEnabled) return
        signals.forEach { refreshSignal(it) }
    }

    suspend fun setSlaRecognitionEnabled(enabled: Boolean): MbCanCommandResult {
        if (!vhalPollingEnabled) {
            return MbCanCommandResult(false, "Android 10 VHAL disabled (Android 9)")
        }
        permissionDeniedReasonOrNull()?.let { deniedReason ->
            return MbCanCommandResult(false, deniedReason)
        }
        val connection = ensureConnected()
        if (connection !is MbCanAvailability.Available) {
            return MbCanCommandResult(false, currentUnavailableReason())
        }
        val raw = if (enabled) 1 else 0
        val ok = withContext(Dispatchers.IO) {
            bridge?.setIntProperty(FirmwareVehicleJsonMapper.VHAL_SLA_ON_OFF_REQ, raw) == true
        }
        if (ok) {
            requestBurstPolling()
            _slaOnOffState.value = if (enabled) MbCanBinaryState.On else MbCanBinaryState.Off
        }
        refreshSignal(MbCanSignal.SlaSpeedLimit)
        return MbCanCommandResult(ok, if (ok) "Set ok" else "Set failed")
    }

    suspend fun refreshSignal(signal: MbCanSignal) {
        if (!vhalPollingEnabled) return
        permissionDeniedReasonOrNull()?.let { deniedReason ->
            applySignalUnavailable(signal, deniedReason)
            return
        }
        val connection = ensureConnected()
        if (connection !is MbCanAvailability.Available) {
            applySignalUnavailable(signal, currentUnavailableReason())
            return
        }

        suspend fun readIntOnIo(canonicalId: Int): Int? = withContext(Dispatchers.IO) {
            val propertyId = FirmwareVehicleJsonMapper.resolveReadPropertyId(canonicalId) ?: canonicalId
            bridge?.getIntProperty(propertyId)
        }

        when (signal) {
            MbCanSignal.SteeringWheelHeat -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.STEERING_WHEEL_HEAT_SWITCH)
                withContext(stateApplyDispatcher) {
                    stateEngine.applySteeringCandidate(raw?.let(::decodeVhalBinaryOneIsOn) ?: MbCanBinaryState.Unknown)
                }
            }
            MbCanSignal.WiperMaintenance -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.WIPER_MAINTENANCE_SWITCH)
                withContext(stateApplyDispatcher) {
                    stateEngine.applyWiperMaintenanceCandidate(raw?.let(::decodeVhalBinaryOneIsOn) ?: MbCanBinaryState.Unknown)
                }
            }
            MbCanSignal.ParkingRadar -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.PARKING_RADAR_SWITCH)
                withContext(stateApplyDispatcher) {
                    stateEngine.applyParkingRadarCandidate(raw?.let(::decodeVhalBinaryTwoIsOn) ?: MbCanBinaryState.Unknown)
                }
            }
            MbCanSignal.FrontWindscreenHeat -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.FRONT_WINDSCREEN_HEAT_SWITCH)
                withContext(stateApplyDispatcher) {
                    stateEngine.applyWindshieldHeatCandidate(raw?.let(::decodeVhalBinaryTwoIsOn) ?: MbCanBinaryState.Unknown)
                }
            }
            MbCanSignal.HvacDefroster -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.HVAC_DEFROSTER_SWITCH)
                withContext(stateApplyDispatcher) {
                    stateEngine.applyHvacDefrosterCandidate(raw?.let(::decodeVhalBinaryTwoIsOn) ?: MbCanBinaryState.Unknown)
                }
            }
            MbCanSignal.HvacAirRecirculation -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.HVAC_AIR_RECIRCULATION)
                withContext(stateApplyDispatcher) {
                    stateEngine.applyHvacAirRecirculationCandidate(
                        raw?.let(MbCanSignalStateEngine::decodeHvacAirRecirculationRaw) ?: MbCanBinaryState.Unknown
                    )
                }
            }
            MbCanSignal.HvacAcPower -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.HVAC_POWER)
                withContext(stateApplyDispatcher) {
                    stateEngine.applyHvacAcPowerCandidate(raw?.let(::decodeVhalBinaryTwoIsOn) ?: MbCanBinaryState.Unknown)
                }
            }
            MbCanSignal.HvacAutoState -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.HVAC_AUTO_STATE)
                withContext(stateApplyDispatcher) {
                    stateEngine.applyHvacAutoStateCandidate(raw?.let(::decodeVhalBinaryTwoIsOn) ?: MbCanBinaryState.Unknown)
                }
            }
            MbCanSignal.HvacSync -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.HVAC_SYNC_SWITCH)
                withContext(stateApplyDispatcher) {
                    stateEngine.applyHvacSyncCandidate(raw?.let(::decodeVhalBinaryTwoIsOn) ?: MbCanBinaryState.Unknown)
                }
            }
            MbCanSignal.HvacDefrosterFront -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION)
                withContext(stateApplyDispatcher) {
                    stateEngine.applyHvacDefrosterFrontCandidate(
                        raw?.let(MbCanSignalStateEngine::decodeHvacFrontDefrostVhalRaw) ?: MbCanBinaryState.Unknown
                    )
                }
            }
            MbCanSignal.HvacPm25 -> {
                val raw = withContext(Dispatchers.IO) {
                    val pm25Id = FirmwareVehicleJsonMapper
                        .resolveReadPropertyId(MbCanKnownVehiclePropertyId.HVAC_PM25_MONITORING)
                        ?: MbCanKnownVehiclePropertyId.HVAC_PM25_MONITORING
                    val aqsId = FirmwareVehicleJsonMapper
                        .resolveReadPropertyId(MbCanKnownVehiclePropertyId.HVAC_AQS)
                        ?: MbCanKnownVehiclePropertyId.HVAC_AQS
                    bridge?.getIntProperty(pm25Id)
                        ?: if (aqsId != pm25Id) bridge?.getIntProperty(aqsId) else null
                }
                val decoded = if (raw == 2) MbCanBinaryState.On else if (raw == 1) MbCanBinaryState.Off else MbCanBinaryState.Unknown
                withContext(stateApplyDispatcher) {
                    _hvacPm25State.value = decoded
                }
            }
            MbCanSignal.TjaIca -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.TJA_ICA)
                withContext(stateApplyDispatcher) {
                    stateEngine.applyTjaIcaCandidate(raw?.let(::decodeVhalBinaryTwoIsOn) ?: MbCanBinaryState.Unknown)
                }
            }
            MbCanSignal.AudioVolume -> {
                val raw = withContext(Dispatchers.IO) {
                    val propertyId = FirmwareVehicleJsonMapper
                        .resolveAudioReadPropertyId(MbCanKnownAudioPropertyId.VOLUME)
                        ?: return@withContext null
                    bridge?.getIntProperty(propertyId)
                }
                withContext(stateApplyDispatcher) {
                    holdLastKnown(_audioVolumeState, raw?.coerceAtLeast(0))
                    if ((raw ?: 0) > 0) _audioVolumeLastNonZeroInSession.value = raw
                }
            }
            MbCanSignal.AudioVolumeSpeed -> {
                val raw = withContext(Dispatchers.IO) {
                    val propertyId = FirmwareVehicleJsonMapper
                        .resolveAudioReadPropertyId(MbCanKnownAudioPropertyId.VOLUME_SPEED)
                        ?: return@withContext null
                    bridge?.getIntProperty(propertyId)
                }
                withContext(stateApplyDispatcher) {
                    holdLastKnown(_audioVolumeSpeedModeState, raw?.let(CarSettingsAudioDomain::decodeVolumeSpeedVhal))
                    stateEngine.applyVolumeSpeedCandidate(
                        raw?.let(MbCanSignalStateEngine::decodeVolumeSpeedRaw) ?: MbCanBinaryState.Unknown
                    )
                }
            }
            MbCanSignal.AudioSource,
            MbCanSignal.AudioKeyToneVolume,
            MbCanSignal.AudioRadarAlarmVolume,
            MbCanSignal.AudioEqMode,
            MbCanSignal.AudioEqBass,
            MbCanSignal.AudioEqMiddle,
            MbCanSignal.AudioEqTreble,
            MbCanSignal.AudioBalance,
            MbCanSignal.AudioFader -> Unit
            MbCanSignal.CarSettingsVehicleParams -> {
                val (eps, drive, driveWet) = withContext(Dispatchers.IO) {
                    val epsId = FirmwareVehicleJsonMapper
                        .resolveReadPropertyId(MbCanKnownVehiclePropertyId.VEHICLE_PROPERTY_EPS_MODE)
                        ?: MbCanKnownVehiclePropertyId.VEHICLE_PROPERTY_EPS_MODE
                    val driveId = FirmwareVehicleJsonMapper
                        .resolveReadPropertyId(MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE)
                        ?: MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE
                    val driveWetId = FirmwareVehicleJsonMapper
                        .resolveReadPropertyId(MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE_6DCT_WET)
                        ?: MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE_6DCT_WET
                    Triple(
                        decodeCarSettingsIntZeroToSix(bridge?.getIntProperty(epsId)),
                        decodeCarSettingsIntZeroToSix(bridge?.getIntProperty(driveId)),
                        decodeCarSettingsIntZeroToSix(bridge?.getIntProperty(driveWetId))
                    )
                }
                withContext(stateApplyDispatcher) {
                    holdLastKnown(_carSettingsEpsMode, eps)
                    holdLastKnown(_carSettingsDriveMode, drive)
                    holdLastKnown(_carSettingsDriveMode6dctWet, driveWet)
                }
            }
            MbCanSignal.AvhSwitch -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.AVH_SWITCH)
                withContext(stateApplyDispatcher) {
                    _avhState.value = raw?.let(::decodeAvhHdcStatusRaw) ?: MbCanBinaryState.Unknown
                }
            }
            MbCanSignal.HdcSwitch -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.HDC_SWITCH)
                withContext(stateApplyDispatcher) {
                    _hdcState.value = raw?.let(::decodeAvhHdcStatusRaw) ?: MbCanBinaryState.Unknown
                }
            }
            MbCanSignal.EspOffSwitch -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.ESC_OFF_SWITCH)
                withContext(stateApplyDispatcher) {
                    _espOffState.value = raw?.let(::decodeVhalBinaryOneIsOn) ?: MbCanBinaryState.Unknown
                }
            }
            MbCanSignal.LasModeSelection -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.LAS_MODE_SELECTION)
                withContext(stateApplyDispatcher) { updateLasModeRaw(raw) }
            }
            MbCanSignal.AccTimeGap -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.ACC_TIME_GAP_SET)
                withContext(stateApplyDispatcher) {
                    holdLastKnown(_accTimeGap, raw?.let(CarSettingsAdasDomain::decodeAccTimeGapStatus))
                }
            }
            MbCanSignal.HmaSwitch -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.HMA_SWITCH)
                withContext(stateApplyDispatcher) {
                    _hmaState.value = raw?.let(::decodeVhalBinaryOneIsOn) ?: MbCanBinaryState.Unknown
                }
            }
            MbCanSignal.Bsd -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.BSD_SWITCH)
                withContext(stateApplyDispatcher) {
                    raw?.let(::decodeVhalBinaryOneIsOn)?.takeIf { it is MbCanBinaryState.On || it is MbCanBinaryState.Off }
                        ?.let { _bsdState.value = it }
                }
            }
            MbCanSignal.Dow -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.DOW_SWITCH)
                withContext(stateApplyDispatcher) {
                    raw?.let(::decodeVhalBinaryOneIsOn)?.takeIf { it is MbCanBinaryState.On || it is MbCanBinaryState.Off }
                        ?.let { _dowState.value = it }
                }
            }
            MbCanSignal.Fcw -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.FCW_SWITCH)
                withContext(stateApplyDispatcher) {
                    raw?.let(::decodeVhalBinaryOneIsOn)?.takeIf { it is MbCanBinaryState.On || it is MbCanBinaryState.Off }
                        ?.let { _fcwState.value = it }
                }
            }
            MbCanSignal.FcwSensitivity -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.FCW_OPTION)
                withContext(stateApplyDispatcher) {
                    holdLastKnown(_fcwSensitivity, raw?.let(CarSettingsAdasDomain::decodeFcwSensitivityVhal))
                }
            }
            MbCanSignal.LdwSensitivity -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.LAS_SENSITIVITY_LEVEL)
                withContext(stateApplyDispatcher) {
                    holdLastKnown(_ldwSensitivity, raw?.let(CarSettingsAdasDomain::decodeLdwSensitivityVhal))
                }
            }
            MbCanSignal.SlaSpeedLimit -> {
                val raw = withContext(Dispatchers.IO) {
                    bridge?.getIntProperty(FirmwareVehicleJsonMapper.VHAL_SLA_ON_OFF_STATUS)
                }
                withContext(stateApplyDispatcher) {
                    _slaOnOffState.value = raw?.let(SlaSpeedLimitDomain::decodeSlaOnOffVhalRaw) ?: MbCanBinaryState.Unknown
                }
            }
            MbCanSignal.AutoLock -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.DOOR_AUTO_LOCK)
                withContext(stateApplyDispatcher) {
                    if (raw != null) _autoLockState.value = decodeVhalBinaryOneIsOn(raw)
                }
            }
            MbCanSignal.AutoUnlock -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.DOOR_IGNOFF_UNLOCK)
                withContext(stateApplyDispatcher) {
                    if (raw != null) _autoUnlockState.value = decodeVhalBinaryOneIsOn(raw)
                }
            }
            MbCanSignal.FollowMeHome -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.HEADLIGHTS_HOMELIGHT_DELAY)
                withContext(stateApplyDispatcher) {
                    holdLastKnown(_followMeHomeMode, raw?.let(FollowMeHomeMode::fromVhalRaw))
                }
            }
            MbCanSignal.DriverUnlockMode -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.DRIVER_UNLOCK_MODE)
                withContext(stateApplyDispatcher) {
                    holdLastKnown(_driverUnlockMode, raw?.takeIf { it in 1..2 })
                }
            }
            MbCanSignal.RemoteLockFeedback -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.DEFENCES_PROMPT)
                withContext(stateApplyDispatcher) {
                    holdLastKnown(_remoteLockFeedback, raw?.let(CarSettingsLocksLightsDomain::decodeRemoteLockFeedbackVhal))
                }
            }
            MbCanSignal.LightControl -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.LIGHT_CONTROL)
                withContext(stateApplyDispatcher) {
                    holdLastKnown(_headlightModeRaw, raw?.takeIf { it in 1..4 })
                }
            }
            MbCanSignal.RearFogLight -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.REAR_FOG_LIGHT)
                withContext(stateApplyDispatcher) {
                    _rearFogState.value = raw?.let(::decodeVhalBinaryOneIsOn) ?: MbCanBinaryState.Unknown
                }
            }
            MbCanSignal.LowBeamHeight -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.HIGHBEAM_ADJUST)
                withContext(stateApplyDispatcher) {
                    holdLastKnown(_lowBeamHeight, raw?.let(CarSettingsLocksLightsDomain::decodeLowBeamHeightVhal))
                }
            }
            MbCanSignal.TurnFlashCount -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.TURN_FLASH_COUNT)
                withContext(stateApplyDispatcher) {
                    holdLastKnown(_turnFlashCount, raw?.let(CarSettingsLocksLightsDomain::decodeTurnFlashCountVhal))
                }
            }
            MbCanSignal.AmbientLight -> {
                val reads = withContext(Dispatchers.IO) {
                    ambientLightPropertyIds.map { id ->
                        val propId = FirmwareVehicleJsonMapper.resolveReadPropertyId(id) ?: id
                        id to bridge?.getIntProperty(propId)
                    }
                }
                withContext(stateApplyDispatcher) {
                    reads.forEach { (id, raw) -> applyAmbientLightRaw(id, raw) }
                }
            }
            MbCanSignal.WiperSensitivity -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.WIPER_SENSITIVITY)
                withContext(stateApplyDispatcher) {
                    holdLastKnown(_wiperSensitivity, raw?.takeIf { it in 1..4 })
                }
            }
            MbCanSignal.RearWiper -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.REAR_WIPER)
                withContext(stateApplyDispatcher) {
                    if (raw != null) _rearWiperState.value = decodeVhalBinaryOneIsOn(raw)
                }
            }
            MbCanSignal.MirrorAutoFold -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.MIRROR_AUTOFOLD)
                withContext(stateApplyDispatcher) {
                    if (raw != null) _mirrorAutoFoldState.value = decodeVhalZeroIsOn(raw)
                }
            }
            MbCanSignal.BodyComfort -> {
                val reads = withContext(Dispatchers.IO) {
                    listOf(
                        bridge?.getIntProperty(VHAL_SUNSHADE_CMD_STS_PROPERTY_ID),
                        bridge?.getIntProperty(VHAL_SUNROOF_CMD_STS_PROPERTY_ID),
                        bridge?.getIntProperty(VHAL_FL_WIN_POSITION_PROPERTY_ID),
                        bridge?.getIntProperty(VHAL_FR_WIN_POSITION_PROPERTY_ID),
                        bridge?.getIntProperty(VHAL_RL_WIN_POSITION_PROPERTY_ID),
                        bridge?.getIntProperty(VHAL_RR_WIN_POSITION_PROPERTY_ID),
                    )
                }
                withContext(stateApplyDispatcher) {
                    applyVhalShadeRoofRaw(reads[0], roof = false)
                    applyVhalShadeRoofRaw(reads[1], roof = true)
                    applyVhalWindowRaw(reads[2]) { prev, v -> prev.copy(windowFl = v) }
                    applyVhalWindowRaw(reads[3]) { prev, v -> prev.copy(windowFr = v) }
                    applyVhalWindowRaw(reads[4]) { prev, v -> prev.copy(windowRl = v) }
                    applyVhalWindowRaw(reads[5]) { prev, v -> prev.copy(windowRr = v) }
                }
            }
            MbCanSignal.HvacCustomMode -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.HVAC_CUSTOM)
                withContext(stateApplyDispatcher) {
                    holdLastKnown(_hvacCustomMode, raw?.let(HvacCustomMode::fromVhalRaw))
                }
            }
            MbCanSignal.HvacAcMax -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.HVAC_AC_MAX)
                withContext(stateApplyDispatcher) {
                    _hvacAcMaxState.value = raw?.let(::decodeVhalBinaryOneIsOn) ?: MbCanBinaryState.Unknown
                }
            }
            MbCanSignal.FragranceSwitch,
            MbCanSignal.FragranceSmell,
            MbCanSignal.FragranceConcentration -> Unit
            MbCanSignal.FirstBlowing -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.POWER_FIRST_BREATH)
                withContext(stateApplyDispatcher) {
                    _firstBlowingState.value = raw?.let(::decodeVhalBinaryOneIsOn) ?: MbCanBinaryState.Unknown
                }
            }
            MbCanSignal.BtReduceFan -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.BT_REDUCED_WIND_SPEED)
                withContext(stateApplyDispatcher) {
                    _btReduceFanState.value = raw?.let(::decodeVhalBinaryOneIsOn) ?: MbCanBinaryState.Unknown
                }
            }
            MbCanSignal.AutoVentilation -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.HVAC_VENTILATION_AUTO_SWITCH)
                withContext(stateApplyDispatcher) {
                    _autoVentilationState.value = raw?.let(::decodeVhalZeroIsOn) ?: MbCanBinaryState.Unknown
                }
            }
            MbCanSignal.HudSwitch -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.HUD_SWITCH)
                withContext(stateApplyDispatcher) {
                    _hudSwitchState.value = raw?.let(::decodeVhalBinaryOneIsOn) ?: MbCanBinaryState.Unknown
                }
            }
            MbCanSignal.HudHeight -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.HUD_HEIGHT)
                withContext(stateApplyDispatcher) { holdLastKnown(_hudHeight, raw?.takeIf { it in 1..10 }) }
            }
            MbCanSignal.HudBrightness -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.HUD_BRIGHTNESS)
                withContext(stateApplyDispatcher) { holdLastKnown(_hudBrightness, raw?.takeIf { it in 1..10 }) }
            }
            MbCanSignal.HudDisplayMode -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.HUD_DISPLAY_MODE)
                withContext(stateApplyDispatcher) { holdLastKnown(_hudDisplayMode, raw?.takeIf { it in 1..2 }) }
            }
            MbCanSignal.HudAutoBrightness -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.HUD_AUTO_BRIGHTNESS)
                withContext(stateApplyDispatcher) {
                    _hudAutoBrightnessState.value = raw?.let(::decodeVhalBinaryOneIsOn) ?: MbCanBinaryState.Unknown
                }
            }
            MbCanSignal.IcmBrightnessMode -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.ICM_BRIGHTNESS_MODE)
                withContext(stateApplyDispatcher) { holdLastKnown(_icmBrightnessMode, raw?.takeIf { it in 0..1 }) }
            }
            MbCanSignal.IcmManualBrightness -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.ICM_BRIGHTNESS_MANUAL)
                withContext(stateApplyDispatcher) { holdLastKnown(_icmManualBrightness, raw?.takeIf { it in 1..10 }) }
            }
            MbCanSignal.OverspeedAlarm -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.OVERSPEED_ALARM_SET)
                withContext(stateApplyDispatcher) {
                    holdLastKnown(_overspeedAlarmKmh, raw?.let(CarSettingsHudDomain::decodeOverspeedKmh))
                }
            }
            MbCanSignal.FrontLeftSeatMode -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.FRONT_LEFT_SEAT_HEAT_VENT_SWITCH)
                val decoded = raw?.let(MbCanSignalStateEngine::decodeSeatModeRaw) ?: MbCanSeatModeState.Unknown
                withContext(stateApplyDispatcher) {
                    stateEngine.applySeatCandidate(MbCanSeatSlot.FrontLeft, decoded)
                }
            }
            MbCanSignal.FrontRightSeatMode -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.FRONT_RIGHT_SEAT_HEAT_VENT_SWITCH)
                val decoded = raw?.let(MbCanSignalStateEngine::decodeSeatModeRaw) ?: MbCanSeatModeState.Unknown
                withContext(stateApplyDispatcher) {
                    stateEngine.applySeatCandidate(MbCanSeatSlot.FrontRight, decoded)
                }
            }
            MbCanSignal.RearLeftSeatMode -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.REAR_LEFT_SEAT_HEAT_SWITCH)
                val decoded = raw?.let(MbCanSignalStateEngine::decodeRearSeatHeatRaw) ?: MbCanSeatModeState.Unknown
                withContext(stateApplyDispatcher) {
                    stateEngine.applySeatCandidate(MbCanSeatSlot.RearLeft, decoded)
                }
            }
            MbCanSignal.RearRightSeatMode -> {
                val raw = readIntOnIo(MbCanKnownVehiclePropertyId.REAR_RIGHT_SEAT_HEAT_SWITCH)
                val decoded = raw?.let(MbCanSignalStateEngine::decodeRearSeatHeatRaw) ?: MbCanSeatModeState.Unknown
                withContext(stateApplyDispatcher) {
                    stateEngine.applySeatCandidate(MbCanSeatSlot.RearRight, decoded)
                }
            }
            MbCanSignal.EngineRpm -> {
                val rpm = withContext(Dispatchers.IO) { decodeEngineRpm(readNumericProperty(VHAL_ENGINE_RPM_PROPERTY_ID)) }
                withContext(stateApplyDispatcher) { _engineRpmState.value = rpm }
            }
            MbCanSignal.EngineTemperature -> {
                val temp = withContext(Dispatchers.IO) {
                    decodeEngineTemperature(readNumericProperty(VHAL_ENGINE_TEMPERATURE_PROPERTY_ID))
                }
                withContext(stateApplyDispatcher) { _engineTemperatureState.value = temp }
            }
            MbCanSignal.CarSpeed -> {
                val spd = withContext(Dispatchers.IO) {
                    readNumericProperty(VHAL_CAR_SPEED_PROPERTY_ID)?.coerceAtLeast(0f)
                }
                withContext(stateApplyDispatcher) { _carSpeedState.value = spd }
            }
            MbCanSignal.WirelessChargingSwitch,
            MbCanSignal.WirelessChargingStatus -> Unit
            MbCanSignal.SteeringAngle -> Unit
        }
    }

    /** Reads door/trunk status from CEM / PLG VHAL properties. */
    fun readVehicleBodyState(previous: VehicleBodyState = VehicleBodyState()): VehicleBodyState? {
        if (!vhalPollingEnabled) return null
        val b = bridge ?: return null
        return VehicleBodyState(
            doorFlOpen = decodeVhalDoorOpen(b.getIntProperty(VHAL_DRIVER_DOOR_STS), previous.doorFlOpen),
            doorFrOpen = decodeVhalDoorOpen(b.getIntProperty(VHAL_PASSENGER_DOOR_STS), previous.doorFrOpen),
            doorRlOpen = decodeVhalDoorOpen(b.getIntProperty(VHAL_REAR_LEFT_DOOR_STS), previous.doorRlOpen),
            doorRrOpen = decodeVhalDoorOpen(b.getIntProperty(VHAL_REAR_RIGHT_DOOR_STS), previous.doorRrOpen),
            tailgateOpen = decodeVhalDoorOpen(b.getIntProperty(VHAL_TAILGATE_STS), previous.tailgateOpen),
            hoodOpen = decodeVhalDoorOpen(b.getIntProperty(VHAL_HOOD_STS), previous.hoodOpen),
            parkingBrakeOn = b.getBooleanPropertyQuiet(VHAL_PARKING_BRAKE_ON) ?: previous.parkingBrakeOn,
        )
    }

    /**
     * Reads reverse gear switch (`289412135`) and PRND (`289408000` fallback `289408001`)
     * from VHAL on Android 10 head units and logs raw value changes to DiagFileLog.
     *
     * @return true if VHAL responded for at least one gear/switch property.
     */
    fun readGearTelemetry(): Boolean {
        if (!vhalPollingEnabled) return false
        val b = bridge ?: return false
        val revRaw = b.getIntPropertyQuiet(VHAL_REVERSE_GEAR_SWITCH)
        val selRaw = b.getIntPropertyQuiet(VHAL_GEAR_SELECTION)
        val curRaw = b.getIntPropertyQuiet(VHAL_CURRENT_GEAR)
        if (revRaw != null) {
            applyVhalReverseGearSwitchRaw(revRaw, source = "poll")
        }
        val selDecoded = selRaw?.let(VehicleGearDomain::decodePrndBitmask)
        val curDecoded = curRaw?.let(VehicleGearDomain::decodePrndBitmask)
        if (selRaw != null) {
            logVhalGearChange(selRaw, isSelection = true, decoded = selDecoded, source = "poll")
        }
        if (curRaw != null) {
            logVhalGearChange(curRaw, isSelection = false, decoded = curDecoded, source = "poll")
        }
        val preferredRaw = when {
            selDecoded != null -> selRaw
            curDecoded != null -> curRaw
            else -> selRaw ?: curRaw
        }
        val preferredDecoded = selDecoded ?: curDecoded
        if (preferredRaw != null) {
            _huGearRawState.value = preferredRaw
            if (_huGearModeState.value != preferredDecoded) {
                _huGearModeState.value = preferredDecoded
            }
        }
        return revRaw != null || selRaw != null || curRaw != null
    }

    private fun applyVhalReverseGearSwitchRaw(raw: Int?, source: String) {
        raw ?: return
        val decoded = VehicleGearDomain.decodeVhalReverseGearSwitch(raw)
        _reverseGearSwitchRawState.value = raw
        if (_reverseGearSwitchState.value != decoded) {
            _reverseGearSwitchState.value = decoded
        }
        if (lastLoggedReverseGearRaw != raw) {
            lastLoggedReverseGearRaw = raw
            vad.dashing.tbox.DiagFileLog.i(
                "GearRaw",
                "a10 revSw src=$source prop=$VHAL_REVERSE_GEAR_SWITCH raw=$raw decoded=$decoded",
            )
        }
    }

    private fun applyVhalGearRaw(raw: Int?, isSelection: Boolean, source: String) {
        raw ?: return
        val decoded = VehicleGearDomain.decodePrndBitmask(raw)
        logVhalGearChange(raw, isSelection = isSelection, decoded = decoded, source = source)
        val selDecoded = lastLoggedGearSelectionRaw?.let(VehicleGearDomain::decodePrndBitmask)
        val effectiveDecoded = if (isSelection && decoded != null) {
            decoded
        } else {
            selDecoded ?: decoded
        }
        val effectiveRaw = if (isSelection && decoded != null) {
            raw
        } else {
            if (selDecoded != null) lastLoggedGearSelectionRaw else raw
        }
        _huGearRawState.value = effectiveRaw
        if (_huGearModeState.value != effectiveDecoded) {
            _huGearModeState.value = effectiveDecoded
        }
    }

    private fun logVhalGearChange(raw: Int, isSelection: Boolean, decoded: String?, source: String) {
        val changed = if (isSelection) {
            if (lastLoggedGearSelectionRaw == raw) false else {
                lastLoggedGearSelectionRaw = raw
                true
            }
        } else {
            if (lastLoggedCurrentGearRaw == raw) false else {
                lastLoggedCurrentGearRaw = raw
                true
            }
        }
        if (changed) {
            val propId = if (isSelection) VHAL_GEAR_SELECTION else VHAL_CURRENT_GEAR
            vad.dashing.tbox.DiagFileLog.i(
                "GearRaw",
                "a10 gear src=$source prop=$propId raw=$raw decoded=$decoded",
            )
        }
    }

    /** Direct VHAL write, bypassing the mbCAN command registry. */
    internal fun trySetIntProperty(propertyId: Int, value: Int): Boolean {
        if (!vhalPollingEnabled) return false
        return bridge?.setIntProperty(propertyId, value) == true
    }

    suspend fun execute(command: MbCanCommand): MbCanCommandResult {
        if (!vhalPollingEnabled) {
            return MbCanCommandResult(false, "Android 10 VHAL disabled (Android 9)")
        }
        permissionDeniedReasonOrNull()?.let { deniedReason ->
            return MbCanCommandResult(false, deniedReason)
        }
        val connection = ensureConnected()
        if (connection !is MbCanAvailability.Available) {
            return MbCanCommandResult(false, currentUnavailableReason())
        }
        return when (command) {
            is MbCanCommand.SetFcwEnabled -> {
                val value = if (command.enabled) 2 else 1
                val ids = listOf(
                    MbCanKnownVehiclePropertyId.FCW_SWITCH,
                    MbCanKnownVehiclePropertyId.ACC_AUTOBRAKE_SW,
                    MbCanKnownVehiclePropertyId.SAFE_DISTANCE_WARNING,
                )
                val ok = withContext(Dispatchers.IO) {
                    ids.all { propertyId ->
                        val effectiveId = FirmwareVehicleJsonMapper.resolveWritePropertyId(propertyId) ?: propertyId
                        bridge?.setIntProperty(effectiveId, value) == true
                    }
                }
                if (ok) requestBurstPolling()
                refreshSignal(MbCanSignal.Fcw)
                MbCanCommandResult(ok, if (ok) "Set ok" else "Set failed", appliedValue = if (ok) value else null)
            }
            is MbCanCommand.ToggleProperty -> {
                val spec = MbCanCommandRegistry.get(command.propertyId)
                    ?: return MbCanCommandResult(false, "No command policy for propertyId=${command.propertyId}")
                val effectivePropertyId = FirmwareVehicleJsonMapper.resolveWritePropertyId(command.propertyId)
                    ?: command.propertyId
                logDebug("ToggleProperty request=${command.propertyId} effective=$effectivePropertyId")
                var canonicalApplied: Int? = null
                val target = when (spec.policy) {
                    is MbCanCommandPolicy.ToggleHvacFrontDefrost -> {
                        val readPropertyId = FirmwareVehicleJsonMapper.resolveReadPropertyId(command.propertyId)
                            ?: command.propertyId
                        val currentRaw = bridge?.getIntProperty(readPropertyId) ?: -1
                        MbCanSignalStateEngine.resolveHvacFrontDefrostVhalToggleTarget(currentRaw)
                    }
                    is MbCanCommandPolicy.ToggleBinary -> if (isVhalBinaryToggleProperty(command.propertyId)) {
                        val readPropertyId = FirmwareVehicleJsonMapper.resolveReadPropertyId(command.propertyId)
                            ?: command.propertyId
                        val currentRaw = bridge?.getIntProperty(readPropertyId)
                        val currentState = currentRaw
                            ?.let { decodeVhalBinaryReadState(command.propertyId, it) }
                            ?: latestBinaryState(command.propertyId)
                        val targetOn = when (currentState) {
                            MbCanBinaryState.On -> false
                            MbCanBinaryState.Off -> true
                            else -> true
                        }
                        canonicalApplied = if (targetOn) spec.policy.onValue else spec.policy.offValue
                        encodeVhalBinaryWriteValue(command.propertyId, targetOn)
                            ?: return MbCanCommandResult(false, "No VHAL write mapping for propertyId=${command.propertyId}")
                    } else {
                        val current = bridge?.getIntProperty(effectivePropertyId)
                            ?: return MbCanCommandResult(false, "Property read failed")
                        val next = when (current) {
                            spec.policy.onValue -> spec.policy.offValue
                            spec.policy.offValue -> spec.policy.onValue
                            else -> spec.policy.unknownFallbackValue
                        }
                        canonicalApplied = next
                        next
                    }
                    else -> return MbCanCommandResult(false, "Toggle unsupported for propertyId=${command.propertyId}")
                }
                val ok = bridge?.setIntProperty(effectivePropertyId, target) == true
                logDebug("ToggleProperty result=$ok propertyId=$effectivePropertyId target=$target")
                if (ok) {
                    if (command.propertyId == MbCanKnownVehiclePropertyId.HVAC_AQS || command.propertyId == MbCanKnownVehiclePropertyId.HVAC_PM25_MONITORING) {
                        val state = if (target == 2) MbCanBinaryState.On else MbCanBinaryState.Off
                        _hvacPm25State.value = state
                        MbCanRepository.updateHvacPm25StateFromCan(state)
                    }
                    requestBurstPolling()
                }
                spec.refreshSignal?.let { refreshSignal(it) }
                MbCanCommandResult(
                    ok,
                    if (ok) "Set ok" else "Set failed",
                    appliedValue = if (ok) canonicalApplied else null,
                )
            }
            is MbCanCommand.SetProperty -> {
                val spec = MbCanCommandRegistry.get(command.propertyId)
                    ?: return MbCanCommandResult(false, "No command policy for propertyId=${command.propertyId}")
                val isAllowed = when (val policy = spec.policy) {
                    is MbCanCommandPolicy.SetExact -> policy.allowedValues.contains(command.value)
                    is MbCanCommandPolicy.SetRange -> command.value in policy.allowedValues
                    is MbCanCommandPolicy.ToggleBinary -> if (command.propertyId in ambientLightSwitchPropertyIds) {
                        command.value in AmbientLightDomain.SWITCH_A10_OFF..AmbientLightDomain.SWITCH_A9_ON
                    } else {
                        command.value == policy.offValue || command.value == policy.onValue
                    }
                    is MbCanCommandPolicy.SetWindowPosition ->
                        BodyComfortWrite.isAllowedWindowValue(command.value, android10 = true)
                    is MbCanCommandPolicy.ToggleHvacFrontDefrost -> command.value in setOf(
                        MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_FACE,
                        MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_FOOT,
                        MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_FACE_FOOT,
                        MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_DEFROST,
                        MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_DEFROST_FOOT,
                        MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_VHAL_FACE,
                        MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_VHAL_DEFROST_FOOT,
                        MbCanKnownVehiclePropertyId.HVAC_FAN_DIRECTION_VHAL_DEFROST,
                        1, 2,
                    )
                    else -> return MbCanCommandResult(false, "Set unsupported for propertyId=${command.propertyId}")
                }
                if (!isAllowed) {
                    return MbCanCommandResult(false, "Value ${command.value} is not allowed")
                }
                val encodedValue = encodeVhalSetValue(command.propertyId, command.value)
                    ?: return MbCanCommandResult(false, "Value ${command.value} cannot be encoded for VHAL")
                val writePropertyIds = FirmwareVehicleJsonMapper.resolveWindowWritePropertyIds(command.propertyId)
                    ?: listOf(
                        FirmwareVehicleJsonMapper.resolveWritePropertyId(command.propertyId)
                            ?: command.propertyId
                    )
                logDebug(
                    "SetProperty request=${command.propertyId} effective=$writePropertyIds " +
                        "value=${command.value} encoded=$encodedValue"
                )
                val ok = writePropertyIds.all { writeId ->
                    bridge?.setIntProperty(writeId, encodedValue) == true
                }
                logDebug("SetProperty result=$ok propertyIds=$writePropertyIds encoded=$encodedValue")
                if (ok) {
                    when (command.propertyId) {
                        MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE -> _carSettingsDriveMode.value = command.value
                        MbCanKnownVehiclePropertyId.VEHICLE_DRIVEMODE_6DCT_WET -> _carSettingsDriveMode6dctWet.value = command.value
                        MbCanKnownVehiclePropertyId.HVAC_AQS,
                        MbCanKnownVehiclePropertyId.HVAC_PM25_MONITORING -> {
                            val state = if (command.value == 2) MbCanBinaryState.On else MbCanBinaryState.Off
                            _hvacPm25State.value = state
                            MbCanRepository.updateHvacPm25StateFromCan(state)
                        }
                    }
                    requestBurstPolling()
                }
                spec.refreshSignal?.let { refreshSignal(it) }
                MbCanCommandResult(
                    ok,
                    if (ok) "Set ok" else "Set failed",
                    appliedValue = if (ok) command.value else null,
                )
            }
            is MbCanCommand.ToggleAudioProperty -> {
                val spec = MbCanAudioCommandRegistry.get(command.propertyId)
                    ?: return MbCanCommandResult(false, "No audio command policy for propertyId=${command.propertyId}")
                val policy = spec.policy as? MbCanCommandPolicy.ToggleBinary
                    ?: return MbCanCommandResult(false, "Toggle unsupported for audio propertyId=${command.propertyId}")
                val effectivePropertyId = FirmwareVehicleJsonMapper.resolveAudioWritePropertyId(command.propertyId)
                    ?: return MbCanCommandResult(false, "No VHAL audio mapping for propertyId=${command.propertyId}")
                logDebug("ToggleAudioProperty request=${command.propertyId} effective=$effectivePropertyId")
                val current = bridge?.getIntProperty(effectivePropertyId)
                    ?: return MbCanCommandResult(false, "Audio property read failed")
                val target = when (current) {
                    policy.onValue -> policy.offValue
                    policy.offValue -> policy.onValue
                    else -> policy.unknownFallbackValue
                }
                val ok = bridge?.setIntProperty(effectivePropertyId, target) == true
                logDebug("ToggleAudioProperty result=$ok propertyId=$effectivePropertyId current=$current target=$target")
                if (ok) requestBurstPolling()
                spec.refreshSignal?.let { refreshSignal(it) }
                MbCanCommandResult(ok, if (ok) "Set ok" else "Set failed", appliedValue = if (ok) target else null)
            }
            is MbCanCommand.SetAudioProperty -> {
                val spec = MbCanAudioCommandRegistry.get(command.propertyId)
                    ?: return MbCanCommandResult(false, "No audio command policy for propertyId=${command.propertyId}")
                val isAllowed = when (val policy = spec.policy) {
                    is MbCanCommandPolicy.SetExact -> policy.allowedValues.contains(command.value)
                    is MbCanCommandPolicy.SetRange -> command.value in policy.allowedValues
                    else -> return MbCanCommandResult(false, "Set unsupported for audio propertyId=${command.propertyId}")
                }
                if (!isAllowed) {
                    return MbCanCommandResult(false, "Value ${command.value} is not allowed")
                }
                val effectivePropertyId = FirmwareVehicleJsonMapper.resolveAudioWritePropertyId(command.propertyId)
                    ?: return MbCanCommandResult(false, "No VHAL audio mapping for propertyId=${command.propertyId}")
                logDebug(
                    "SetAudioProperty request=${command.propertyId} effective=$effectivePropertyId " +
                        "value=${command.value}"
                )
                val ok = bridge?.setIntProperty(effectivePropertyId, command.value) == true
                logDebug("SetAudioProperty result=$ok propertyId=$effectivePropertyId value=${command.value}")
                if (ok) requestBurstPolling()
                spec.refreshSignal?.let { refreshSignal(it) }
                MbCanCommandResult(
                    ok,
                    if (ok) "Set ok" else "Set failed",
                    appliedValue = if (ok) command.value else null,
                )
            }
            is MbCanCommand.RefreshSignal -> {
                logDebug("RefreshSignal ${command.signal}")
                refreshSignal(command.signal)
                MbCanCommandResult(true, "Refresh requested")
            }
        }
    }

    suspend fun setAudioVolume(value: Int): MbCanCommandResult {
        if (!vhalPollingEnabled) {
            return MbCanCommandResult(false, "Android 10 VHAL disabled (Android 9)")
        }
        permissionDeniedReasonOrNull()?.let { deniedReason ->
            return MbCanCommandResult(false, deniedReason)
        }
        val connection = ensureConnected()
        if (connection !is MbCanAvailability.Available) {
            return MbCanCommandResult(false, currentUnavailableReason())
        }
        val target = value.coerceAtLeast(0)
        val effectiveVolumeId = FirmwareVehicleJsonMapper.resolveAudioWritePropertyId(MbCanKnownAudioPropertyId.VOLUME)
            ?: return MbCanCommandResult(false, "No VHAL audio volume mapping")
        logDebug("setAudioVolume request=$value effectivePropertyId=$effectiveVolumeId")
        val ok = bridge?.setIntProperty(effectiveVolumeId, target) == true
        logDebug("setAudioVolume result=$ok value=$target propertyId=$effectiveVolumeId")
        if (ok) {
            requestBurstPolling()
            _audioVolumeState.value = target
            if (target > 0) _audioVolumeLastNonZeroInSession.value = target
        }
        return MbCanCommandResult(ok, if (ok) "Set ok" else "Set failed")
    }

    fun rememberAudioVolumeLastNonZeroInSession(value: Int) {
        if (value > 0) {
            _audioVolumeLastNonZeroInSession.value = value
        }
    }

    fun audioVolumeRestoreCandidate(defaultValue: Int = 10): Int {
        return (_audioVolumeLastNonZeroInSession.value ?: defaultValue).coerceAtLeast(1)
    }

    private fun decodeAudioVolumeSpeedMode(raw: Int): Int? = raw.takeIf { it in 1..4 }

    private fun cancelDebouncedClearSource(sourceId: String) {
        pendingDebouncedClearJobs.remove(sourceId)?.cancel()
    }
}
