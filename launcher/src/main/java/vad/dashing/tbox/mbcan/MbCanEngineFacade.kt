package vad.dashing.tbox.mbcan

import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import vad.dashing.tbox.mbcan.MbCanEngineFacade.canGetVehicleParam
import vad.dashing.tbox.mbcan.MbCanEngineFacade.ensureInitialized
import vad.dashing.tbox.mbcan.MbCanEngineFacade.syncVehicleCfgCmdListener
import vad.dashing.tbox.CanDataRepository
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.ui.launcher.LauncherCpuAffinity
import vad.dashing.tbox.ui.launcher.LauncherTireRepository
import vad.dashing.tbox.ui.launcher.LauncherVehicleAlertsRepository
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

sealed class MbCanAvailability {
    data object Unknown : MbCanAvailability()
    data object Available : MbCanAvailability()
    data class Unavailable(val reason: String) : MbCanAvailability()
}

data class MbCanRadioFrequencySnapshot(
    val frequency: Int,
    val status: Int,
    val valid: Int,
    val level: Int,
    val rev: Int,
)

data class MbCanRadioProgramStateSnapshot(
    val level: Int,
    val radioType: Int,
    val noise: Int,
    val multiPath: Int,
    val freDeviation: Int,
    val rev: Int,
)

/**
 * Reflection-only bridge to vendor mbCAN classes.
 * Keeps app build/runtime safe when vendor library is absent.
 */
object MbCanEngineFacade {
    private const val ENGINE_CLASS = "com.mengbo.mbCan.MBCanEngine"
    private const val DATA_TYPE_CLASS = "com.mengbo.mbCan.defines.MBCanDataType"
    private const val LOG_TAG = "TBoxCan"

    private val availabilityRef = AtomicReference<MbCanAvailability>(MbCanAvailability.Unknown)
    private val callbackFallbackScope = CoroutineScope(SupervisorJob() + LauncherCpuAffinity.canBusDispatcher)
    private var engineInstance: Any? = null
    private var getMbCanDataMethod: Method? = null
    private var canSetWindowStatusMethod: Method? = null
    private var canGetVehicleParamMethod: Method? = null
    private var canGetVehicleValueMethod: Method? = null
    private var canSetVehicleParamMethod: Method? = null
    private var canRadioSetMethod: Method? = null
    private var canSetAirConditionMethod: Method? = null
    private var canGetVehicleParamStringMethod: Method? = null
    private var canGetAudioParamMethod: Method? = null
    private var canSetAudioParamMethod: Method? = null
    private var subscribeMethod: Method? = null
    private var unSubscribeMethod: Method? = null
    private var registerCarSettingsListenerMethod: Method? = null
    private var unregisterCarSettingsListenerMethod: Method? = null
    private var registAirPurgeListenerMethod: Method? = null
    private var unregistAirPurgeListenerMethod: Method? = null
    private var settingsTelemetryProxy: Any? = null
    private var airPurgeListenerProxy: Any? = null
    private var registCmdListenerMethod: Method? = null
    private var unRegistCmdListenerMethod: Method? = null
    private var dataTypeEnumClass: Class<out Enum<*>>? = null
    private var cfgVehicleDataType: Any? = null
    private var cfgAudioDataType: Any? = null
    private var vehicleCfgCmdListenerProxy: Any? = null
    private var audioCfgCmdListenerProxy: Any? = null
    private var registHardKeyListenerMethod: Method? = null
    private var unRegistHardKeyListenerMethod: Method? = null
    @Volatile
    private var hardKeyCallback: ((keyCode: Int, keyAction: Int, extra: Byte) -> Unit)? = null
    private var hardKeyListenerProxy: Any? = null
    private var registGaspedStatusListenerMethod: Method? = null
    private var unRegistGaspedStatusListenerMethod: Method? = null
    private var gaspedStatusListenerProxy: Any? = null
    private var registVehicleListenerMethod: Method? = null
    private var unRegistVehicleListenerMethod: Method? = null
    @Volatile
    private var turnLightCallback: ((left: Byte, right: Byte) -> Unit)? = null
    private var vehicleListenerProxy: Any? = null
    @Volatile
    private var initialized = false

    private val missingSentinel: Any = Any()
    private val reflectionClassCache = ConcurrentHashMap<String, Any>()
    private val reflectionMethodCache = ConcurrentHashMap<Pair<Class<*>, String>, Any>()
    private val reflectionFieldCache = ConcurrentHashMap<Pair<Class<*>, String>, Any>()
    @Volatile
    private var windowConstructorCache: Constructor<*>? = null
    private val lastVehicleCfgValues = ConcurrentHashMap<Int, Int>()
    private val lastAudioCfgValues = ConcurrentHashMap<Int, Int>()

    @Volatile
    private var lastSpeed: Float? = null
    @Volatile
    private var lastSpeedPushMs: Long = 0L
    @Volatile
    private var lastEngineRpm: Float? = null
    @Volatile
    private var lastRpmPushMs: Long = 0L
    @Volatile
    private var lastEngineTemp: Float? = null
    @Volatile
    private var lastBcmLightKey: Int? = null
    @Volatile
    private var lastBcmWiperStatus: Int? = null
    @Volatile
    private var lastWpcSnapshot: WirelessChargingCanSnapshot? = null

    private fun getCachedClass(className: String): Class<*>? {
        val cached = reflectionClassCache[className]
        if (cached != null) return cached as? Class<*>
        val clazz = runCatching { Class.forName(className) }.getOrNull()
        reflectionClassCache[className] = clazz ?: missingSentinel
        return clazz
    }

    private fun getCachedZeroArgMethod(clazz: Class<*>, methodName: String): Method? {
        val key = clazz to methodName
        val cached = reflectionMethodCache[key]
        if (cached != null) return cached as? Method
        val method = runCatching {
            clazz.getMethod(methodName)
        }.getOrNull() ?: clazz.methods.firstOrNull { it.name == methodName && it.parameterCount == 0 }
        reflectionMethodCache[key] = method ?: missingSentinel
        return method
    }

    private fun getCachedDeclaredField(clazz: Class<*>, fieldName: String): Field? {
        val key = clazz to fieldName
        val cached = reflectionFieldCache[key]
        if (cached != null) return cached as? Field
        val field = runCatching {
            clazz.getDeclaredField(fieldName).apply { isAccessible = true }
        }.getOrNull()
        reflectionFieldCache[key] = field ?: missingSentinel
        return field
    }

    private fun defaultProxyReturn(returnType: Class<*>): Any? = when (returnType) {
        java.lang.Boolean.TYPE -> false
        java.lang.Byte.TYPE -> 0.toByte()
        java.lang.Short.TYPE -> 0.toShort()
        java.lang.Integer.TYPE -> 0
        java.lang.Long.TYPE -> 0L
        java.lang.Float.TYPE -> 0f
        java.lang.Double.TYPE -> 0.0
        java.lang.Character.TYPE -> '\u0000'
        else -> null
    }

    /**
     * Vendor native mbCAN (`MBCan_Vehicle_Get` / `getMbCanData`) is not thread-safe:
     * concurrent calls abort with `stack corruption detected` / SIGBUS.
     * Serialize every native engine entry point on this lock.
     */
    private val nativeLock = Any()

    private inline fun <T> withNativeLock(block: () -> T): T = synchronized(nativeLock, block)

    val availability: MbCanAvailability
        get() = availabilityRef.get()

    fun isInitialized(): Boolean = initialized

    @Synchronized
    fun probeAvailability(): MbCanAvailability {
        if (availabilityRef.get() is MbCanAvailability.Available && initialized) {
            return MbCanAvailability.Available
        }
        return try {
            Class.forName(ENGINE_CLASS, false, MbCanEngineFacade::class.java.classLoader)
            Log.i(LOG_TAG, "probeAvailability: engine class found")
            MbCanAvailability.Unknown
        } catch (t: Throwable) {
            Log.w(LOG_TAG, "probeAvailability: ${t.javaClass.simpleName}: ${t.message}")
            MbCanAvailability.Unavailable("${t.javaClass.simpleName}: ${t.message ?: "unknown"}")
        }.also { availabilityRef.set(it) }
    }

    @Synchronized
    fun ensureInitialized(): MbCanAvailability {
        if (availabilityRef.get() is MbCanAvailability.Available) return MbCanAvailability.Available
        try {
            val engineClass = Class.forName(ENGINE_CLASS)
            val getInstance = engineClass.getMethod("getInstance")
            val instance = getInstance.invoke(null) ?: run {
                val unavailable = MbCanAvailability.Unavailable("MBCanEngine.getInstance() returned null")
                availabilityRef.set(unavailable)
                return unavailable
            }
            engineInstance = instance
            getMbCanDataMethod = runCatching {
                engineClass.getMethod("getMbCanData", Int::class.javaPrimitiveType, Class::class.java)
            }.getOrNull()
            canSetWindowStatusMethod = runCatching {
                val windowCls = Class.forName("com.mengbo.mbCan.entity.MBCanVehicleWindow")
                engineClass.getMethod("canSetWindowStatus", windowCls)
            }.getOrNull()
            canGetVehicleParamMethod = engineClass.getMethod("canGetVehicleParam", Int::class.javaPrimitiveType)
            canGetVehicleValueMethod = runCatching {
                engineClass.getMethod("canGetVehicleValue", Int::class.javaPrimitiveType)
            }.getOrNull()
            canSetVehicleParamMethod =
                engineClass.getMethod("canSetVehicleParam", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            canRadioSetMethod = runCatching {
                engineClass.getMethod(
                    "canRadioSet",
                    Int::class.javaPrimitiveType,
                    Int::class.javaPrimitiveType,
                )
            }.getOrNull()
            canSetAirConditionMethod = runCatching {
                engineClass.getMethod("canSetAirCondition", Class.forName("com.mengbo.mbCan.entity.MBAirCondition"))
            }.getOrNull()
            // Optional vendor entry point (string properties: Wi-Fi SSID/PSK/MAC, BT address...).
            // Absent on some firmware — must not fail the whole init.
            canGetVehicleParamStringMethod = runCatching {
                engineClass.getMethod("canGetVehicleParamString", Int::class.javaPrimitiveType)
            }.getOrNull()
            canGetAudioParamMethod =
                engineClass.getMethod("canGetAudioParam", Int::class.javaPrimitiveType)
            canSetAudioParamMethod =
                engineClass.getMethod("canSetAudioParam", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            subscribeMethod = engineClass.getMethod("subscribeCanDataWithList", ArrayList::class.java)
            unSubscribeMethod = engineClass.getMethod("unSubscribeCanDataWithList", ArrayList::class.java)
            registerCarSettingsListenerMethod =
                engineClass.getMethod("registIMBCarSettingsListener", Class.forName("com.mengbo.mbCan.interfaces.IMBCanSettingsCallback"))
            unregisterCarSettingsListenerMethod = engineClass.getMethod("unregistIMBCarSettingsListener")
            registAirPurgeListenerMethod = runCatching {
                engineClass.getMethod("registIMBAirPurgeListener", Class.forName("com.mengbo.mbCan.interfaces.IMBAirPurgeListener"))
            }.getOrNull()
            unregistAirPurgeListenerMethod = runCatching {
                engineClass.getMethod("unRegistIMBAirPurgeListener")
            }.getOrNull()
            registCmdListenerMethod = engineClass.getMethod(
                "registCMDListener",
                Class.forName(DATA_TYPE_CLASS),
                Class.forName("com.mengbo.mbCan.interfaces.IMBCmdListener")
            )
            unRegistCmdListenerMethod = engineClass.getMethod("unRegistCMDListener", Class.forName(DATA_TYPE_CLASS))
            registHardKeyListenerMethod = runCatching {
                engineClass.getMethod("registHardKeyListener", Class.forName("com.mengbo.mbCan.interfaces.IMBHardKeyListener"))
            }.getOrNull()
            unRegistHardKeyListenerMethod = runCatching {
                engineClass.getMethod("unRegistHardKeyListener")
            }.getOrNull()
            registGaspedStatusListenerMethod = runCatching {
                engineClass.getMethod(
                    "registIMBCanVehicleGaspedStatusListener",
                    Class.forName("com.mengbo.mbCan.interfaces.IMBCanVehicleGaspedStatusCallback")
                )
            }.getOrNull()
            unRegistGaspedStatusListenerMethod = runCatching {
                engineClass.getMethod("unRegistIMBCanVehicleGaspedStatusListener")
            }.getOrNull()
            registVehicleListenerMethod = runCatching {
                engineClass.getMethod("registVehicleListener", Class.forName("com.mengbo.mbCan.interfaces.IMBVehicleListener"))
            }.getOrNull()
            unRegistVehicleListenerMethod = runCatching {
                engineClass.getMethod("unRegistVehicleListener")
            }.getOrNull()
            @Suppress("UNCHECKED_CAST")
            val dataTypeClass = Class.forName(DATA_TYPE_CLASS) as Class<out Enum<*>>
            dataTypeEnumClass = dataTypeClass
            cfgVehicleDataType = java.lang.Enum.valueOf(dataTypeClass, "eMBCAN_CFG_VEHICLE")
            cfgAudioDataType = java.lang.Enum.valueOf(dataTypeClass, "eMBCAN_CFG_AUDIO")
            initialized = true
            availabilityRef.set(MbCanAvailability.Available)
            Log.i(LOG_TAG, "ensureInitialized: OK")
            runCatching { LauncherCpuAffinity.reapplyCanBusAffinityIfEnabledAsync() }
            runCatching { unsubscribeUnusedChannels() }
            runCatching { syncGaspedStatusListener(true) }
            runCatching { ensureHardKeyListener() }
            runCatching { ensureVehicleListener() }
            runCatching { CcsRememberedSetpoint.ensureStarted() }
        } catch (t: Throwable) {
            initialized = false
            availabilityRef.set(MbCanAvailability.Unavailable("${t.javaClass.simpleName}: ${t.message ?: "unknown"}"))
            Log.w(LOG_TAG, "ensureInitialized failed: ${t.javaClass.simpleName}: ${t.message}")
        }
        return availabilityRef.get()
    }

    fun getCachedVehicleParam(propertyId: Int): Int? = lastVehicleCfgValues[propertyId]

    fun updateCachedVehicleParam(propertyId: Int, value: Int) {
        lastVehicleCfgValues[propertyId] = value
    }

    fun canGetVehicleParam(propertyId: Int): Int? {
        if (ensureInitialized() !is MbCanAvailability.Available) return null
        vad.dashing.tbox.DclLogRecorder.recordCanRx()
        val res = try {
            withNativeLock {
                (canGetVehicleParamMethod?.invoke(engineInstance, propertyId) as? Int)
            }
        } catch (_: Throwable) {
            null
        }
        if (res != null) {
            lastVehicleCfgValues[propertyId] = res
        }
        return res
    }

    /** [com.mengbo.mbCan.MBCanEngine.canGetAudioParam] — [com.mengbo.mbCan.defines.MBAudioProperty] ordinal ids. */
    fun canGetAudioParam(propertyId: Int): Int? {
        if (ensureInitialized() !is MbCanAvailability.Available) return null
        vad.dashing.tbox.DclLogRecorder.recordCanRx()
        return try {
            withNativeLock {
                (canGetAudioParamMethod?.invoke(engineInstance, propertyId) as? Int)
            }
        } catch (_: Throwable) {
            null
        }
    }

    /** [com.mengbo.mbCan.MBCanEngine.canSetAudioParam] — [com.mengbo.mbCan.defines.MBAudioProperty] value ids. */
    fun canSetAudioParam(propertyId: Int, value: Int): Int? {
        if (ensureInitialized() !is MbCanAvailability.Available) return null
        vad.dashing.tbox.DclLogRecorder.recordCanTx()
        return try {
            withNativeLock {
                (canSetAudioParamMethod?.invoke(engineInstance, propertyId, value) as? Int)
            }
        } catch (_: Throwable) {
            null
        }
    }

    fun canSetVehicleParam(propertyId: Int, value: Int): Int? {
        if (ensureInitialized() !is MbCanAvailability.Available) return null
        vad.dashing.tbox.DclLogRecorder.recordCanTx()
        DclLogRecorder.log("CAN_TX", "canSetVehicleParam propId=$propertyId value=$value")
        val res = try {
            withNativeLock {
                (canSetVehicleParamMethod?.invoke(engineInstance, propertyId, value) as? Int)
            }
        } catch (_: Throwable) {
            null
        }
        if (res != null && res >= 0) {
            lastVehicleCfgValues[propertyId] = value
            vad.dashing.tbox.ui.launcher.LauncherVehicleControlRepository.notifyVehicleParamChanged(propertyId, value)
        }
        return res
    }

    fun canSetAirCondition(airCondition: com.mengbo.mbCan.entity.MBAirCondition): Int? {
        if (ensureInitialized() !is MbCanAvailability.Available) return null
        DclLogRecorder.recordCanTx()
        DclLogRecorder.log("CAN_TX", "canSetAirCondition $airCondition")
        return try {
            withNativeLock {
                (canSetAirConditionMethod?.invoke(engineInstance, airCondition) as? Int)
            }
        } catch (_: Throwable) {
            null
        }
    }

    /** [com.mengbo.mbCan.MBCanEngine.canGetVehicleParamString] — Disabled: native libmbCan.so causes SIGABRT (use of deleted local reference). */
    fun canGetVehicleParamString(@Suppress("UNUSED_PARAMETER") propertyId: Int): String? {
        // Disabled: libmbCan.so nativeCanVehicleGetString triggers fatal JNI error: use of deleted local reference (SIGABRT).
        return null
    }

    /** Thread-safe [com.mengbo.mbCan.MBCanEngine.canGetVehicleValue]. */
    fun canGetVehicleValue(propertyId: Int): ByteArray? {
        if (ensureInitialized() !is MbCanAvailability.Available) return null
        val inst = engineInstance ?: return null
        val method = canGetVehicleValueMethod ?: return null
        DclLogRecorder.recordCanRx()
        return runCatching {
            withNativeLock {
                method.invoke(inst, propertyId) as? ByteArray
            }
        }.getOrNull()
    }

    /** Thread-safe [com.mengbo.mbCan.MBCanEngine.canRadioSet]. */
    fun canRadioSet(cmdType: Int, value: Int): Int? {
        if (ensureInitialized() !is MbCanAvailability.Available) return null
        val inst = engineInstance ?: return null
        val method = canRadioSetMethod ?: return null
        DclLogRecorder.recordCanTx()
        DclLogRecorder.log("CAN_TX", "canRadioSet cmdType=$cmdType value=$value")
        Log.i(LOG_TAG, "canRadioSet: cmdType=$cmdType value=$value")
        return runCatching {
            withNativeLock {
                (method.invoke(inst, cmdType, value) as? Number)?.toInt()
            }
        }.getOrNull()
    }

    /** Reads [com.mengbo.mbCan.entity.MBCanRadioFrequencyInfo] (data type 19). */
    fun readRadioFrequencyInfo(): MbCanRadioFrequencySnapshot? {
        val cls = getCachedClass("com.mengbo.mbCan.entity.MBCanRadioFrequencyInfo") ?: return null
        val obj = getMbCanData(19, cls) ?: return null
        return runCatching {
            MbCanRadioFrequencySnapshot(
                frequency = (getCachedZeroArgMethod(cls, "getFrequency")?.invoke(obj) as? Number)?.toInt() ?: 0,
                status = ((getCachedZeroArgMethod(cls, "getStatus")?.invoke(obj) as? Number)?.toInt() ?: 0) and 0xFF,
                valid = ((getCachedZeroArgMethod(cls, "getValid")?.invoke(obj) as? Number)?.toInt() ?: 0) and 0xFF,
                level = ((getCachedZeroArgMethod(cls, "getLevel")?.invoke(obj) as? Number)?.toInt() ?: 0) and 0xFF,
                rev = ((getCachedZeroArgMethod(cls, "getRev")?.invoke(obj) as? Number)?.toInt() ?: 0) and 0xFF,
            )
        }.getOrNull()
    }

    /** Reads [com.mengbo.mbCan.entity.MBRadioProgramState] (data type 30). */
    fun readRadioProgramState(): MbCanRadioProgramStateSnapshot? {
        val cls = getCachedClass("com.mengbo.mbCan.entity.MBRadioProgramState") ?: return null
        val obj = getMbCanData(30, cls) ?: return null
        return runCatching {
            MbCanRadioProgramStateSnapshot(
                level = ((getCachedZeroArgMethod(cls, "getLevel")?.invoke(obj) as? Number)?.toInt() ?: 0) and 0xFF,
                radioType = ((getCachedZeroArgMethod(cls, "getRadioType")?.invoke(obj) as? Number)?.toInt() ?: 0) and 0xFF,
                noise = (getCachedZeroArgMethod(cls, "getNoise")?.invoke(obj) as? Number)?.toInt() ?: 0,
                multiPath = ((getCachedZeroArgMethod(cls, "getMultiPath")?.invoke(obj) as? Number)?.toInt() ?: 0) and 0xFF,
                freDeviation = ((getCachedZeroArgMethod(cls, "getFreDeviation")?.invoke(obj) as? Number)?.toInt() ?: 0) and 0xFF,
                rev = (getCachedZeroArgMethod(cls, "getRev")?.invoke(obj) as? Number)?.toInt() ?: 0,
            )
        }.getOrNull()
    }

    /**
     * Thread-safe [com.mengbo.mbCan.MBCanEngine.getMbCanData].
     * Call sites outside this facade must use this — direct reflection races with
     * [canGetVehicleParam] and aborts native with stack corruption.
     */
    fun getMbCanData(dataType: Int, dataClass: Class<*>): Any? {
        if (ensureInitialized() !is MbCanAvailability.Available) return null
        vad.dashing.tbox.DclLogRecorder.recordCanRx()
        val inst = engineInstance ?: return null
        val method = getMbCanDataMethod ?: return null
        return runCatching {
            withNativeLock {
                method.invoke(inst, dataType, dataClass)
            }
        }.getOrNull()
    }

    /** Returns true if the BCM indicates the brake pedal is currently depressed. */
    fun readBrakePedalPressed(): Boolean {
        return runCatching {
            val bcmClass = getCachedClass("com.mengbo.mbCan.entity.MBCanVehicleBcmStatus") ?: return false
            val bcm = getMbCanData(21, bcmClass) ?: return false
            val sts = (getCachedZeroArgMethod(bcmClass, "getBrakePedalSts")?.invoke(bcm) as? Number)?.toInt() ?: 0
            sts > 0
        }.getOrDefault(false)
    }

    /**
     * Uses the same native API as the OEM CarSettings window controls.
     * Updates target positions for any windows specified in [positions].
     * Unspecified windows retain their latest BCM positions.
     */
    fun setWindowPositions(positions: Map<Int, Int>): Int? {
        if (ensureInitialized() !is MbCanAvailability.Available) return null
        val inst = engineInstance ?: return null
        val getMbCanData = getMbCanDataMethod ?: return null
        val setWindowMethod = canSetWindowStatusMethod ?: return null
        val bcmClass = getCachedClass("com.mengbo.mbCan.entity.MBCanVehicleBcmStatus") ?: return null
        val windowClass = getCachedClass("com.mengbo.mbCan.entity.MBCanVehicleWindow") ?: return null
        return runCatching {
            synchronized(nativeLock) {
                val bcm = getMbCanData.invoke(inst, 21, bcmClass) ?: return null
                val current = getCachedZeroArgMethod(bcmClass, "getVehicleWindow")?.invoke(bcm) ?: return null
                var frontRight = (getCachedZeroArgMethod(windowClass, "getFRWindow")?.invoke(current) as Number).toByte()
                var frontLeft = (getCachedZeroArgMethod(windowClass, "getFLWindow")?.invoke(current) as Number).toByte()
                var rearRight = (getCachedZeroArgMethod(windowClass, "getRRWindow")?.invoke(current) as Number).toByte()
                var rearLeft = (getCachedZeroArgMethod(windowClass, "getRLWindow")?.invoke(current) as Number).toByte()

                positions[0]?.let { frontLeft = it.coerceIn(0, 100).toByte() }
                positions[1]?.let { frontRight = it.coerceIn(0, 100).toByte() }
                positions[2]?.let { rearLeft = it.coerceIn(0, 100).toByte() }
                positions[3]?.let { rearRight = it.coerceIn(0, 100).toByte() }

                val ctor = windowConstructorCache ?: windowClass.getConstructor(
                    Byte::class.javaPrimitiveType,
                    Byte::class.javaPrimitiveType,
                    Byte::class.javaPrimitiveType,
                    Byte::class.javaPrimitiveType,
                ).also { windowConstructorCache = it }
                val command = ctor.newInstance(
                    frontRight,
                    frontLeft,
                    rearRight,
                    rearLeft,
                )
                (setWindowMethod.invoke(inst, command) as? Number)?.toInt()
            }
        }.getOrNull()
    }

    fun setWindowPosition(windowIndex: Int, positionPercent: Int): Int? =
        setWindowPositions(mapOf(windowIndex to positionPercent))

    fun setDriverWindowPosition(positionPercent: Int): Int? =
        setWindowPosition(windowIndex = 0, positionPercent = positionPercent)

    fun readWindowPosition(windowIndex: Int): Int? {
        if (ensureInitialized() !is MbCanAvailability.Available) return null
        val inst = engineInstance ?: return null
        val getMbCanData = getMbCanDataMethod ?: return null
        val bcmClass = getCachedClass("com.mengbo.mbCan.entity.MBCanVehicleBcmStatus") ?: return null
        val windowClass = getCachedClass("com.mengbo.mbCan.entity.MBCanVehicleWindow") ?: return null
        val getter = when (windowIndex) {
            0 -> "getFLWindow"
            1 -> "getFRWindow"
            2 -> "getRLWindow"
            3 -> "getRRWindow"
            else -> return null
        }
        return runCatching {
            synchronized(nativeLock) {
                val bcm = getMbCanData.invoke(inst, 21, bcmClass) ?: return null
                val current = getCachedZeroArgMethod(bcmClass, "getVehicleWindow")?.invoke(bcm) ?: return null
                (getCachedZeroArgMethod(windowClass, getter)?.invoke(current) as Number)
                    .toInt()
                    .coerceIn(0, 100)
            }
        }.getOrNull()
    }

    /**
     * Sends raw window target bytes via OEM [MBCanEngine.canSetWindowStatus].
     * Value -1 leaves that pane unchanged.
     */
    fun canSetWindowStatus(fr: Int, fl: Int, rr: Int, rl: Int): Int? {
        if (ensureInitialized() !is MbCanAvailability.Available) return null
        val inst = engineInstance ?: return null
        val setWindowMethod = canSetWindowStatusMethod ?: return null
        val windowClass = getCachedClass("com.mengbo.mbCan.entity.MBCanVehicleWindow") ?: return null
        vad.dashing.tbox.DclLogRecorder.recordCanTx()
        return runCatching {
            synchronized(nativeLock) {
                val ctor = windowConstructorCache ?: windowClass.getConstructor(
                    Byte::class.javaPrimitiveType,
                    Byte::class.javaPrimitiveType,
                    Byte::class.javaPrimitiveType,
                    Byte::class.javaPrimitiveType,
                ).also { windowConstructorCache = it }
                val command = ctor.newInstance(
                    fr.toByte(),
                    fl.toByte(),
                    rr.toByte(),
                    rl.toByte(),
                )
                (setWindowMethod.invoke(inst, command) as? Number)?.toInt()
            }
        }.getOrNull()
    }

    fun readSunshadeRaw(): Int? = canGetVehicleParam(MbCanKnownVehiclePropertyId.SUNSHADE_POS)

    fun readSunroofRaw(): Int? = canGetVehicleParam(MbCanKnownVehiclePropertyId.SUNROOF_CONTROL)

    fun readBcmBodyComfort(): BodyComfortBcmRaw? {
        if (ensureInitialized() !is MbCanAvailability.Available) return null
        val inst = engineInstance ?: return null
        val getMbCanData = getMbCanDataMethod ?: return null
        val bcmClass = getCachedClass("com.mengbo.mbCan.entity.MBCanVehicleBcmStatus") ?: return null
        val windowClass = getCachedClass("com.mengbo.mbCan.entity.MBCanVehicleWindow")
        return runCatching {
            synchronized(nativeLock) {
                val bcm = getMbCanData.invoke(inst, 21, bcmClass) ?: return null
                val sunRoof = runCatching {
                    (getCachedZeroArgMethod(bcmClass, "getSunRoof")?.invoke(bcm) as? Number)?.toInt()
                }.getOrNull()
                val winObj = getCachedZeroArgMethod(bcmClass, "getVehicleWindow")?.invoke(bcm)
                val fl = if (winObj != null && windowClass != null) {
                    (getCachedZeroArgMethod(windowClass, "getFLWindow")?.invoke(winObj) as? Number)?.toInt()
                } else null
                val fr = if (winObj != null && windowClass != null) {
                    (getCachedZeroArgMethod(windowClass, "getFRWindow")?.invoke(winObj) as? Number)?.toInt()
                } else null
                val rl = if (winObj != null && windowClass != null) {
                    (getCachedZeroArgMethod(windowClass, "getRLWindow")?.invoke(winObj) as? Number)?.toInt()
                } else null
                val rr = if (winObj != null && windowClass != null) {
                    (getCachedZeroArgMethod(windowClass, "getRRWindow")?.invoke(winObj) as? Number)?.toInt()
                } else null
                BodyComfortBcmRaw(
                    sunRoof = sunRoof,
                    windowFl = fl,
                    windowFr = fr,
                    windowRl = rl,
                    windowRr = rr,
                )
            }
        }.getOrNull()
    }

    fun subscribe(dataTypeNames: Set<String>): Int? {
        if (ensureInitialized() !is MbCanAvailability.Available) return null
        if (dataTypeNames.isEmpty()) return 0
        val enumClass = dataTypeEnumClass ?: return null
        return try {
            val list = ArrayList<Any>(dataTypeNames.size)
            dataTypeNames.forEach { name ->
                val enumValue = java.lang.Enum.valueOf(enumClass, name)
                list.add(enumValue)
            }
            synchronized(nativeLock) {
                subscribeMethod?.invoke(engineInstance, list) as? Int
            }
        } catch (_: Throwable) {
            null
        }
    }

    fun unSubscribe(dataTypeNames: Set<String>): Int? {
        if (ensureInitialized() !is MbCanAvailability.Available) return null
        if (dataTypeNames.isEmpty()) return 0
        val enumClass = dataTypeEnumClass ?: return null
        return try {
            val list = ArrayList<Any>(dataTypeNames.size)
            dataTypeNames.forEach { name ->
                val enumValue = java.lang.Enum.valueOf(enumClass, name)
                list.add(enumValue)
            }
            synchronized(nativeLock) {
                unSubscribeMethod?.invoke(engineInstance, list) as? Int
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun unsubscribeUnusedChannels() {
        val unusedTypes = setOf(
            "eMBCAN_DTC",
            "eMBCAN_UART_TEST_RESULT",
            "eMBCAN_USB_DEVICE",
            "eMBCAN_UPGRADE_PROGRESS",
            "eMBCAN_VEHICLE_CEM_FRAG",
            "eMBCAN_VEHICLE_ICM_FAULT_INFO",
            "eMBCAN_INSTRUMENT_CMDREPLY",
            "eMBCAN_VEHICLE_INVERTER_STATUS",
            "eMBCAN_CHARGING_RESERVE",
            "eMBCAN_VEHICLE_EBS_SOC",
            "eMBCAN_CFG_DMS",
            "eMBCAN_DVR_STATUS",
            "eMBCAN_VEHICLE_DVR_PARAM",
            "eMBCAN_RADIO_PROGRAMSTATE",
        )
        val res = unSubscribe(unusedTypes)
        Log.i(LOG_TAG, "unsubscribeUnusedChannels: unsubscribed ${unusedTypes.size} channels, res=$res")
    }

    private fun forwardVehicleSpeedPush(speed: Float?) {
        val prev = lastSpeed
        if (speed == prev) return
        val now = SystemClock.elapsedRealtime()
        val isStopping = speed == 0f && (prev ?: 0f) > 0f
        val delta: Float = if (prev != null && speed != null) kotlin.math.abs(speed - prev) else Float.MAX_VALUE
        if (!isStopping && delta < 1.0f && ((now - lastSpeedPushMs) < 80L)) {
            return
        }
        lastSpeed = speed
        lastSpeedPushMs = now
        MbCanRepository.scheduleCarSpeedPush(speed)
    }

    /**
     * Single [com.mengbo.mbCan.interfaces.IMBCanSettingsCallback] on [MBCanEngine] — forwards speed/engine
     * pushes into [MbCanRepository]. Safe to call once after [ensureInitialized]; no-op if already registered.
     */
    @Synchronized
    fun registerSettingsTelemetryBridge() {
        if (settingsTelemetryProxy != null) return
        if (ensureInitialized() !is MbCanAvailability.Available) return
        val inst = engineInstance ?: return
        val iface = getCachedClass("com.mengbo.mbCan.interfaces.IMBCanSettingsCallback") ?: return
        val loader = iface.classLoader ?: return
        val handler = InvocationHandler { proxy: Any?, method: Method, args: Array<out Any?>? ->
            when (method.name) {
                "equals" -> return@InvocationHandler (args?.getOrNull(0) === proxy)
                "hashCode" -> return@InvocationHandler System.identityHashCode(proxy)
                "toString" -> return@InvocationHandler "MbCanSettingsTelemetryProxy"
            }
            vad.dashing.tbox.DclLogRecorder.recordCanRx()
            when (method.name) {
                "onCanVehicleSpeed" -> {
                    val fromArgs = runCatching {
                        when (val raw = args?.getOrNull(0)) {
                            is Number -> raw.toFloat()
                            else -> {
                                if (raw == null) null
                                else {
                                    val getter = getCachedZeroArgMethod(raw.javaClass, "getSpeed")
                                    (getter?.invoke(raw) as? Number)?.toFloat()
                                }
                            }
                        }
                    }.getOrNull()
                    if (fromArgs != null) {
                        forwardVehicleSpeedPush(fromArgs)
                    } else {
                        // Avoid blocking vendor callback thread / re-acquiring nativeLock synchronously.
                        callbackFallbackScope.launch {
                            forwardVehicleSpeedPush(readVehicleSpeed())
                        }
                    }
                }
                "onVehicleEngineStatusChange" -> {
                    val engine = args?.getOrNull(0)
                    if (engine != null) {
                        val rpm = runCatching {
                            val getter = getCachedZeroArgMethod(engine.javaClass, "getfSpeed")
                            (getter?.invoke(engine) as? Number)?.toFloat()
                        }.getOrNull()
                        val temperature = runCatching {
                            val getter = getCachedZeroArgMethod(engine.javaClass, "getfTemperture")
                            (getter?.invoke(engine) as? Number)?.toFloat()
                        }.getOrNull()
                        if (rpm == lastEngineRpm && temperature == lastEngineTemp) {
                            return@InvocationHandler defaultProxyReturn(method.returnType)
                        }
                        if (rpm != lastEngineRpm) {
                            val now = SystemClock.elapsedRealtime()
                            val isRpmStopping = rpm == 0f && (lastEngineRpm ?: 0f) > 0f
                            val rpmDelta: Float = if (rpm != null && lastEngineRpm != null) kotlin.math.abs(rpm - lastEngineRpm!!) else Float.MAX_VALUE
                            if (isRpmStopping || rpmDelta >= 50f || ((now - lastRpmPushMs) >= 80L)) {
                                lastEngineRpm = rpm
                                lastRpmPushMs = now
                                MbCanRepository.scheduleEngineRpmPush(rpm)
                            }
                        }
                        if (temperature != lastEngineTemp) {
                            lastEngineTemp = temperature
                            MbCanRepository.scheduleEngineTemperaturePush(temperature)
                        }
                    }
                }
                "onCanVehicleTires" -> {
                    // Same push as OEM carsettings MBTiresView (WarningSts / pressure / temp).
                    LauncherTireRepository.applyFromMbCan(args?.getOrNull(0))
                }
                "onVehicleIcmFaultInfoChange" -> {
                    LauncherVehicleAlertsRepository.applyIcmFaultInfo(args?.getOrNull(0))
                }
                "onVehicleBcmStatusChange" -> {
                    val bcm = args?.getOrNull(0)
                    if (bcm != null) {
                        val lightSts = runCatching {
                            getCachedZeroArgMethod(bcm.javaClass, "getLightStatus")?.invoke(bcm)
                        }.getOrNull()
                        val low = if (lightSts != null) {
                            runCatching {
                                (getCachedZeroArgMethod(lightSts.javaClass, "getLowBeamSts")?.invoke(lightSts) as? Number)?.toInt()
                            }.getOrNull() ?: runCatching {
                                (getCachedDeclaredField(lightSts.javaClass, "nLowBeamSts")?.get(lightSts) as? Number)?.toInt()
                            }.getOrNull() ?: 0
                        } else 0
                        val high = if (lightSts != null) {
                            runCatching {
                                (getCachedZeroArgMethod(lightSts.javaClass, "getHighBeamSts")?.invoke(lightSts) as? Number)?.toInt()
                            }.getOrNull() ?: runCatching {
                                (getCachedDeclaredField(lightSts.javaClass, "nHighBeamSts")?.get(lightSts) as? Number)?.toInt()
                            }.getOrNull() ?: 0
                        } else 0
                        val hmaVal = runCatching {
                            (getCachedZeroArgMethod(bcm.javaClass, "getHMA_Status")?.invoke(bcm) as? Number)?.toInt()
                        }.getOrNull() ?: 0

                        val rainVal = runCatching {
                            (getCachedZeroArgMethod(bcm.javaClass, "getRainDetectedSts")?.invoke(bcm) as? Number)?.toInt()
                        }.getOrNull() ?: runCatching {
                            (getCachedDeclaredField(bcm.javaClass, "nRainDetectedSts")?.get(bcm) as? Number)?.toInt()
                        }.getOrNull() ?: 0
                        CanDataRepository.updateRainSensorDetected(rainVal >= 2)

                        val wiperVal = runCatching {
                            (getCachedZeroArgMethod(bcm.javaClass, "getWiperSts")?.invoke(bcm) as? Number)?.toInt()
                        }.getOrNull() ?: runCatching {
                            (getCachedDeclaredField(bcm.javaClass, "nWiperSts")?.get(bcm) as? Number)?.toInt()
                        }.getOrNull()

                        if (wiperVal != null && lastBcmWiperStatus != wiperVal) {
                            lastBcmWiperStatus = wiperVal
                            vad.dashing.tbox.ui.launcher.LauncherVehicleControlRepository.notifyBcmWiperChanged(wiperVal)
                            MbCanRepository.scheduleBcmWiperPush(wiperVal)
                        }

                        val reverseRaw = runCatching {
                            (getCachedZeroArgMethod(bcm.javaClass, "getReverseGearSwitch")?.invoke(bcm) as? Number)?.toInt()
                        }.getOrNull() ?: runCatching {
                            (getCachedDeclaredField(bcm.javaClass, "nReverseGearSwitch")?.get(bcm) as? Number)?.toInt()
                        }.getOrNull()
                        if (reverseRaw != null) {
                            MbCanRepository.scheduleReverseGearSwitchPush(reverseRaw, source = "bcm_cb")
                        }

                        // OEM CEM A9: 2 = ON, 1 / 0 = OFF (High beam flash pulses 1 -> 2 -> 1)
                        val lowOn = low == 2
                        val highOn = high == 2
                        val hmaOn = hmaVal == 2

                        val key = (if (lowOn) 1 else 0) or (if (highOn) 2 else 0) or (if (hmaOn) 4 else 0)
                        if (lastBcmLightKey != key) {
                            lastBcmLightKey = key
                            MbCanRepository.scheduleBcmLightPush(
                                lowBeam = lowOn,
                                highBeam = highOn,
                                hmaOn = hmaOn,
                            )
                        }
                    }
                }
                "onWpcStatusChange" -> {
                    val wpcObj = args?.getOrNull(0)
                    val snapshot = if (wpcObj != null) parseWpcStatus(wpcObj) else null
                    if (snapshot != lastWpcSnapshot) {
                        lastWpcSnapshot = snapshot
                        if (snapshot != null) {
                            vad.dashing.tbox.DiagFileLog.i(
                                "WpcRaw",
                                "chargSts=${snapshot.chargStatus} phoneDet=${snapshot.phoneDetectionStatus} " +
                                    "fast=${snapshot.superFastCharge} elec=${snapshot.electricity} fod=${snapshot.foreignBodyWarning}",
                            )
                        }
                        MbCanRepository.updateWpcStatusFromCan(snapshot)
                    }
                }
                "onVehicleConsumptionChange" -> {
                    // Штатный расход с CAN игнорируется: расчёт среднего расхода идет только по пройденному расстоянию и потраченному бензину
                }
            }
            defaultProxyReturn(method.returnType)
        }
        val proxy = Proxy.newProxyInstance(loader, arrayOf(iface), handler)
        settingsTelemetryProxy = proxy
        try {
            withNativeLock {
                registerCarSettingsListenerMethod?.invoke(inst, proxy)
            }
        } catch (_: Throwable) {
            settingsTelemetryProxy = null
        }
        if (settingsTelemetryProxy != null) {
            callbackFallbackScope.launch {
                readWpcStatus()?.let { snapshot ->
                    if (lastWpcSnapshot == null) {
                        lastWpcSnapshot = snapshot
                        vad.dashing.tbox.DiagFileLog.i(
                            "WpcRaw",
                            "init chargSts=${snapshot.chargStatus} phoneDet=${snapshot.phoneDetectionStatus} " +
                                "fast=${snapshot.superFastCharge} elec=${snapshot.electricity} fod=${snapshot.foreignBodyWarning}",
                        )
                        MbCanRepository.updateWpcStatusFromCan(snapshot)
                    }
                }
            }
        }
        registerAirPurgeBridge()
    }

    @Synchronized
    fun unregisterSettingsTelemetryBridge() {
        unregisterAirPurgeBridge()
        val inst = engineInstance
        if (inst != null && settingsTelemetryProxy != null) {
            try {
                withNativeLock {
                    unregisterCarSettingsListenerMethod?.invoke(inst)
                }
            } catch (_: Throwable) {
            }
        }
        settingsTelemetryProxy = null
        lastWpcSnapshot = null
        MbCanRepository.updateWpcStatusFromCan(null)
        LauncherTireRepository.clear()
    }

    @Synchronized
    fun registerAirPurgeBridge() {
        if (airPurgeListenerProxy != null) return
        if (ensureInitialized() !is MbCanAvailability.Available) return
        val inst = engineInstance ?: return
        val iface = getCachedClass("com.mengbo.mbCan.interfaces.IMBAirPurgeListener") ?: return
        val loader = iface.classLoader ?: return
        val handler = InvocationHandler { proxy: Any?, method: Method, args: Array<out Any?>? ->
            when (method.name) {
                "equals" -> return@InvocationHandler (args?.getOrNull(0) === proxy)
                "hashCode" -> return@InvocationHandler System.identityHashCode(proxy)
                "toString" -> return@InvocationHandler "MbCanAirPurgeListenerProxy"
            }
            if (method.name == "onPMChanged" && args != null && args.isNotEmpty()) {
                val pm25Obj = args[0]
                if (pm25Obj != null) {
                    val inside = runCatching {
                        (getCachedZeroArgMethod(pm25Obj.javaClass, "getPM25Indensity")?.invoke(pm25Obj) as? Number)?.toInt()?.toUInt()
                    }.getOrNull()
                    val outside = runCatching {
                        (getCachedZeroArgMethod(pm25Obj.javaClass, "getPM25outdensity")?.invoke(pm25Obj) as? Number)?.toInt()?.toUInt()
                    }.getOrNull()

                    if (inside != null && inside > 0u && inside < 65535u) {
                        CanDataRepository.updateInsideAirQuality(inside)
                    }
                    if (outside != null && outside > 0u && outside < 65535u) {
                        CanDataRepository.updateOutsideAirQuality(outside)
                    }
                }
            }
            defaultProxyReturn(method.returnType)
        }
        val proxy = Proxy.newProxyInstance(loader, arrayOf(iface), handler)
        airPurgeListenerProxy = proxy
        try {
            withNativeLock {
                registAirPurgeListenerMethod?.invoke(inst, proxy)
            }
            Log.i(LOG_TAG, "registerAirPurgeBridge: registered IMBAirPurgeListener")
        } catch (t: Throwable) {
            Log.w(LOG_TAG, "registerAirPurgeBridge failed", t)
            airPurgeListenerProxy = null
        }
    }

    @Synchronized
    fun unregisterAirPurgeBridge() {
        val inst = engineInstance
        if (inst != null && airPurgeListenerProxy != null) {
            try {
                withNativeLock {
                    unregistAirPurgeListenerMethod?.invoke(inst)
                }
            } catch (_: Throwable) {
            }
        }
        airPurgeListenerProxy = null
    }

    /**
     * Registers a single [com.mengbo.mbCan.interfaces.IMBCmdListener] for [eMBCAN_CFG_VEHICLE] when [active],
     * unregisters when inactive. OEM [unRegistCMDListener] clears all listeners for that data type.
     */
    @Synchronized
    fun syncVehicleCfgCmdListener(active: Boolean) {
        if (!active) {
            unregisterVehicleCfgCmdListener()
            return
        }
        if (vehicleCfgCmdListenerProxy != null) return
        if (ensureInitialized() !is MbCanAvailability.Available) return
        val inst = engineInstance ?: return
        val dt = cfgVehicleDataType ?: return
        val iface = getCachedClass("com.mengbo.mbCan.interfaces.IMBCmdListener") ?: return
        val loader = iface.classLoader ?: return
        val handler = InvocationHandler { proxy: Any?, method: Method, args: Array<out Any?>? ->
            when (method.name) {
                "equals" -> return@InvocationHandler (args?.getOrNull(0) === proxy)
                "hashCode" -> return@InvocationHandler System.identityHashCode(proxy)
                "toString" -> return@InvocationHandler "MbCanVehicleCfgCmdListenerProxy"
            }
            vad.dashing.tbox.DclLogRecorder.recordCanRx()
            if (method.name == "onCmdChanged" && args != null && args.size >= 4) {
                val modular = (args[0] as Number).toInt() and 0xFF
                val rev = (args[1] as Number).toInt() and 0xFF
                val item = (args[2] as Number).toInt() and 0xFFFF
                val value = (args[3] as Number).toInt()
                val prev = lastVehicleCfgValues[item]
                if (prev != null && prev == value) {
                    return@InvocationHandler defaultProxyReturn(method.returnType)
                }
                lastVehicleCfgValues[item] = value
                vad.dashing.tbox.ui.launcher.LauncherVehicleControlRepository.notifyVehicleParamChanged(item, value)
                if (DclLogRecorder.isLoggingActive() || MbCanDiagnostics.enabled.value) {
                    MbCanDiagnostics.log(
                        "DEBUG",
                        "cfgVehiclePush modular=$modular rev=$rev item=$item value=$value"
                    )
                }
                if (DclLogRecorder.isRadioTestLoggingActive() && item in RADIO_TEST_VEHICLE_PROP_IDS) {
                    DclLogRecorder.logRadioTestAsyncPush(
                        source = "eMBCAN_CFG_VEHICLE",
                        modular = modular,
                        rev = rev,
                        item = item,
                        itemName = radioVehiclePropLabel(item),
                        value = value,
                        prevValue = prev,
                    )
                }
                MbCanRepository.scheduleVehicleCfgPush(modular, item, value)
            }
            defaultProxyReturn(method.returnType)
        }
        val proxy = Proxy.newProxyInstance(loader, arrayOf(iface), handler)
        vehicleCfgCmdListenerProxy = proxy
        try {
            withNativeLock {
                registCmdListenerMethod?.invoke(inst, dt, proxy)
            }
        } catch (_: Throwable) {
            vehicleCfgCmdListenerProxy = null
        }
    }

    @Synchronized
    private fun unregisterVehicleCfgCmdListener() {
        val inst = engineInstance
        val dt = cfgVehicleDataType
        if (inst != null && vehicleCfgCmdListenerProxy != null && dt != null) {
            try {
                withNativeLock {
                    unRegistCmdListenerMethod?.invoke(inst, dt)
                }
            } catch (_: Throwable) {
            }
        }
        vehicleCfgCmdListenerProxy = null
    }

    /**
     * Registers [IMBCmdListener] for [eMBCAN_CFG_AUDIO] (same [onCmdChanged] shape as vehicle cfg).
     * Independent from [syncVehicleCfgCmdListener]; OEM clears listeners per data type on unregister.
     */
    @Synchronized
    fun syncAudioCfgCmdListener(active: Boolean) {
        if (!active) {
            unregisterAudioCfgCmdListener()
            return
        }
        if (audioCfgCmdListenerProxy != null) return
        if (ensureInitialized() !is MbCanAvailability.Available) return
        val inst = engineInstance ?: return
        val dt = cfgAudioDataType ?: return
        val iface = getCachedClass("com.mengbo.mbCan.interfaces.IMBCmdListener") ?: return
        val loader = iface.classLoader ?: return
        val handler = InvocationHandler { proxy: Any?, method: Method, args: Array<out Any?>? ->
            when (method.name) {
                "equals" -> return@InvocationHandler (args?.getOrNull(0) === proxy)
                "hashCode" -> return@InvocationHandler System.identityHashCode(proxy)
                "toString" -> return@InvocationHandler "MbCanAudioCfgCmdListenerProxy"
            }
            vad.dashing.tbox.DclLogRecorder.recordCanRx()
            if (method.name == "onCmdChanged" && args != null && args.size >= 4) {
                val modular = (args[0] as Number).toInt() and 0xFF
                val rev = (args[1] as Number).toInt() and 0xFF
                val item = (args[2] as Number).toInt() and 0xFFFF
                val value = (args[3] as Number).toInt()
                val prev = lastAudioCfgValues[item]
                if (prev != null && prev == value) {
                    return@InvocationHandler defaultProxyReturn(method.returnType)
                }
                lastAudioCfgValues[item] = value
                if (DclLogRecorder.isLoggingActive() || MbCanDiagnostics.enabled.value) {
                    MbCanDiagnostics.log(
                        "DEBUG",
                        "cfgAudioPush modular=$modular rev=$rev item=$item value=$value"
                    )
                }
                if (DclLogRecorder.isRadioTestLoggingActive()) {
                    DclLogRecorder.logRadioTestAsyncPush(
                        source = "eMBCAN_CFG_AUDIO",
                        modular = modular,
                        rev = rev,
                        item = item,
                        itemName = audioPropLabel(item),
                        value = value,
                        prevValue = prev,
                    )
                }
                MbCanRepository.scheduleAudioCfgPush(modular, item, value)
            }
            defaultProxyReturn(method.returnType)
        }
        val proxy = Proxy.newProxyInstance(loader, arrayOf(iface), handler)
        audioCfgCmdListenerProxy = proxy
        try {
            withNativeLock {
                registCmdListenerMethod?.invoke(inst, dt, proxy)
            }
        } catch (_: Throwable) {
            audioCfgCmdListenerProxy = null
        }
    }

    private val RADIO_TEST_VEHICLE_PROP_IDS = intArrayOf(
        MbCanKnownVehiclePropertyId.SET_RADIO_FREQUANCE_MODE,
        MbCanKnownVehiclePropertyId.SET_RADIO_RESEARCH_STS,
        MbCanKnownVehiclePropertyId.SET_RADIO_SOURCE_STATION_MODE,
        157, // eVEHICLE_SET_RRM_ONSTS
        MbCanKnownVehiclePropertyId.FMRADIO_FREQUANCE_VALUE,
        MbCanKnownVehiclePropertyId.AMRADIO_FREQUANCE_VALUE,
        160, // eVEHICLE_KNOB_STS
        MbCanKnownVehiclePropertyId.SET_FREQUENCY_STS,
    )

    private fun radioVehiclePropLabel(item: Int): String? = when (item) {
        MbCanKnownVehiclePropertyId.SET_RADIO_FREQUANCE_MODE -> "eVEHICLE_SET_RADIO_FREQUANCE_MODE"
        MbCanKnownVehiclePropertyId.SET_RADIO_RESEARCH_STS -> "eVEHICLE_SET_RADIO_RESEARCH_STS"
        MbCanKnownVehiclePropertyId.SET_RADIO_SOURCE_STATION_MODE -> "eVEHICLE_SET_RADIO_SOURCE_STATION_MODE"
        157 -> "eVEHICLE_SET_RRM_ONSTS"
        MbCanKnownVehiclePropertyId.FMRADIO_FREQUANCE_VALUE -> "eVEHICLE_FMRADIO_FREQUANCE_VALUE"
        MbCanKnownVehiclePropertyId.AMRADIO_FREQUANCE_VALUE -> "eVEHICLE_AMRADIO_FREQUANCE_VALUE"
        160 -> "eVEHICLE_KNOB_STS"
        MbCanKnownVehiclePropertyId.SET_FREQUENCY_STS -> "eVEHICLE_SET_FREQUENCY_STS"
        else -> null
    }

    private fun audioPropLabel(item: Int): String? = when (item) {
        MbCanKnownAudioPropertyId.SOURCE -> "eAUDIO_PROPERTY_SOURCE"
        MbCanKnownAudioPropertyId.VOLUME -> "eAUDIO_PROPERTY_VOLUME"
        MbCanKnownAudioPropertyId.BALANCE -> "eAUDIO_PROPERTY_BALANCE_BALANCE"
        MbCanKnownAudioPropertyId.FADER -> "eAUDIO_PROPERTY_BALANCE_FADER"
        MbCanKnownAudioPropertyId.EQ_BAND_BASS -> "eAUDIO_PROPERTY_EQBAND_BASS"
        MbCanKnownAudioPropertyId.EQ_BAND_MIDDLE -> "eAUDIO_PROPERTY_EQBAND_MIDDLE"
        MbCanKnownAudioPropertyId.EQ_BAND_TREBLE -> "eAUDIO_PROPERTY_EQBAND_TREBLE"
        MbCanKnownAudioPropertyId.EQ_MODE -> "eAUDIO_PROPERTY_EQMODE"
        MbCanKnownAudioPropertyId.VOLUME_RADAR -> "eAUDIO_PROPERTY_VOLUME_RADAS"
        MbCanKnownAudioPropertyId.VOLUME_SPEED -> "eAUDIO_PROPERTY_VOLUME_SPEED"
        MbCanKnownAudioPropertyId.VOLUME_KEY -> "eAUDIO_PROPERTY_VOLUME_KEY"
        else -> null
    }

    /**
     * Reads RPM from [com.mengbo.mbCan.entity.MBCanVehicleEngine#getfSpeed()] via
     * [com.mengbo.mbCan.MBCanEngine.getMbCanData] data type 22 (eMBCAN_VEHICLE_ENGINE).
     */
    fun readVehicleEngineRpm(): Float? {
        if (ensureInitialized() !is MbCanAvailability.Available) return null
        val inst = engineInstance ?: return null
        val getMbCanData = getMbCanDataMethod ?: return null
        val engCls = getCachedClass("com.mengbo.mbCan.entity.MBCanVehicleEngine") ?: return null
        val speedGetter = getCachedZeroArgMethod(engCls, "getfSpeed") ?: return null
        return runCatching {
            withNativeLock {
                val engObj = getMbCanData.invoke(inst, 22, engCls) ?: return null
                (speedGetter.invoke(engObj) as? Number)?.toFloat()
            }
        }.getOrNull()
    }

    /**
     * Reads coolant temperature from [com.mengbo.mbCan.entity.MBCanVehicleEngine#getfTemperture()].
     */
    fun readVehicleEngineTemperature(): Float? {
        if (ensureInitialized() !is MbCanAvailability.Available) return null
        val inst = engineInstance ?: return null
        val getMbCanData = getMbCanDataMethod ?: return null
        val engCls = getCachedClass("com.mengbo.mbCan.entity.MBCanVehicleEngine") ?: return null
        val tempGetter = getCachedZeroArgMethod(engCls, "getfTemperture") ?: return null
        return runCatching {
            withNativeLock {
                val engObj = getMbCanData.invoke(inst, 22, engCls) ?: return null
                (tempGetter.invoke(engObj) as? Number)?.toFloat()
            }
        }.getOrNull()
    }

    /**
     * Reads speed from [com.mengbo.mbCan.entity.MBCanVehicleSpeed#getSpeed()] via
     * [com.mengbo.mbCan.MBCanEngine.getMbCanData] data type 1 (eMBCAN_VEHICLE_SPEED).
     */
    fun readVehicleSpeed(): Float? {
        if (ensureInitialized() !is MbCanAvailability.Available) return null
        val inst = engineInstance ?: return null
        val getMbCanData = getMbCanDataMethod ?: return null
        val speedCls = getCachedClass("com.mengbo.mbCan.entity.MBCanVehicleSpeed") ?: return null
        val speedGetter = getCachedZeroArgMethod(speedCls, "getSpeed") ?: return null
        return runCatching {
            withNativeLock {
                val speedObj = getMbCanData.invoke(inst, 1, speedCls) ?: return null
                (speedGetter.invoke(speedObj) as? Number)?.toFloat()
            }
        }.getOrNull()
    }

    /**
     * Reads door/trunk state from [com.mengbo.mbCan.defines.MBCanDataType.eMBCAN_VEHICLE_DOOR] (5).
     * Returns null when mbCAN is unavailable or data is missing.
     */
    fun readVehicleDoor(): LauncherVehicleDoorSnapshot? {
        if (ensureInitialized() !is MbCanAvailability.Available) return null
        val inst = engineInstance ?: return null
        val getMbCanData = getMbCanDataMethod ?: return null
        val doorCls = getCachedClass("com.mengbo.mbCan.entity.MBCanVehicleDoor") ?: return null
        return runCatching {
            withNativeLock {
                val doorObj = getMbCanData.invoke(inst, 5, doorCls) ?: return null
                LauncherVehicleDoorSnapshot(
                    driverDoor = getCachedZeroArgMethod(doorCls, "getDriverDoorSts")?.invoke(doorObj) as Byte,
                    passengerDoor = getCachedZeroArgMethod(doorCls, "getPsngrDoorSts")?.invoke(doorObj) as Byte,
                    rearLeftDoor = getCachedZeroArgMethod(doorCls, "getLHRdoorSts")?.invoke(doorObj) as Byte,
                    rearRightDoor = getCachedZeroArgMethod(doorCls, "getRHRDoorSts")?.invoke(doorObj) as Byte,
                    trunk = getCachedZeroArgMethod(doorCls, "getTrunkSts")?.invoke(doorObj) as Byte,
                    hood = getCachedZeroArgMethod(doorCls, "getHoodSts")?.invoke(doorObj) as Byte,
                )
            }
        }.getOrNull()
    }

    /**
     * Reads raw `(nGear, nGearValidSts)` from [com.mengbo.mbCan.entity.MBCanVehicleSpeed]
     * via `eMBCAN_VEHICLE_GEAR` (20), falling back to `eMBCAN_VEHICLE_SPEED` (1).
     */
    fun readVehicleGearRaw(): Pair<Int, Int?>? {
        if (ensureInitialized() !is MbCanAvailability.Available) return null
        val inst = engineInstance ?: return null
        val getMbCanData = getMbCanDataMethod ?: return null
        val speedCls = getCachedClass("com.mengbo.mbCan.entity.MBCanVehicleSpeed") ?: return null
        return runCatching {
            withNativeLock {
                val speedObj = getMbCanData.invoke(inst, 20, speedCls)
                    ?: getMbCanData.invoke(inst, 1, speedCls)
                    ?: return null
                val gear = (getCachedZeroArgMethod(speedCls, "getGear")?.invoke(speedObj) as? Number)?.toInt()
                    ?: return null
                val valid = (getCachedZeroArgMethod(speedCls, "getGearValidSts")?.invoke(speedObj) as? Number)?.toInt()
                gear to valid
            }
        }.getOrNull()
    }

    /**
     * Reads raw `nReverseGearSwitch` from [com.mengbo.mbCan.entity.MBCanVehicleBcmStatus]
     * via `eMBCAN_VEHICLE_BCM_STATUS` (21).
     */
    fun readReverseGearSwitchRaw(): Int? {
        if (ensureInitialized() !is MbCanAvailability.Available) return null
        val inst = engineInstance ?: return null
        val getMbCanData = getMbCanDataMethod ?: return null
        val bcmCls = getCachedClass("com.mengbo.mbCan.entity.MBCanVehicleBcmStatus") ?: return null
        return runCatching {
            withNativeLock {
                val bcmObj = getMbCanData.invoke(inst, 21, bcmCls) ?: return null
                (getCachedZeroArgMethod(bcmCls, "getReverseGearSwitch")?.invoke(bcmObj) as? Number)?.toInt()
            }
        }.getOrNull()
    }

    /**
     * Reads wireless phone charging status from [com.mengbo.mbCan.defines.MBCanDataType.eMBCAN_WPC_STATUS] (14).
     */
    fun readWpcStatus(): WirelessChargingCanSnapshot? {
        if (ensureInitialized() !is MbCanAvailability.Available) return null
        val inst = engineInstance ?: return null
        val getMbCanData = getMbCanDataMethod ?: return null
        val wpcCls = getCachedClass("com.mengbo.mbCan.entity.MBCanWpcStatus") ?: return null
        return runCatching {
            withNativeLock {
                val wpcObj = getMbCanData.invoke(inst, 14, wpcCls) ?: return null
                parseWpcStatus(wpcObj)
            }
        }.getOrNull()
    }

    private fun parseWpcStatus(wpcObj: Any): WirelessChargingCanSnapshot? {
        val cls = wpcObj.javaClass
        return runCatching {
            val chargSts = (getCachedZeroArgMethod(cls, "getChargStatus")?.invoke(wpcObj) as? Number)?.toInt()?.and(0xFF) ?: 0
            val phoneDet = (getCachedZeroArgMethod(cls, "getWPC_PhoneDetection_Status")?.invoke(wpcObj) as? Number)?.toInt()?.and(0xFF) ?: 0
            val superFast = (getCachedZeroArgMethod(cls, "getEnter_super_fast_charge")?.invoke(wpcObj) as? Number)?.toInt()?.and(0xFF) ?: 0
            val electricity = (getCachedZeroArgMethod(cls, "getWPC_Electricity")?.invoke(wpcObj) as? Number)?.toFloat() ?: 0f
            val foreignBody = (getCachedZeroArgMethod(cls, "getnWCM_ForeignBodyDetectedWaring")?.invoke(wpcObj) as? Number)?.toInt()?.and(0xFF) ?: 0
            WirelessChargingCanSnapshot(
                chargStatus = chargSts,
                phoneDetectionStatus = phoneDet,
                superFastCharge = superFast,
                electricity = electricity,
                foreignBodyWarning = foreignBody,
            )
        }.getOrNull()
    }

    @Synchronized
    private fun unregisterAudioCfgCmdListener() {
        val inst = engineInstance
        val dt = cfgAudioDataType
        if (inst != null && audioCfgCmdListenerProxy != null && dt != null) {
            try {
                withNativeLock {
                    unRegistCmdListenerMethod?.invoke(inst, dt)
                }
            } catch (_: Throwable) {
            }
        }
        audioCfgCmdListenerProxy = null
    }

    /**
     * Debug snapshot from [com.mengbo.mbCan.MBCanEngine.getMbCanData] (native cache only; no CycleData).
     * 1 = [com.mengbo.mbCan.defines.MBCanDataType.eMBCAN_VEHICLE_SPEED],
     * 22 / 29 = [com.mengbo.mbCan.defines.MBCanDataType.eMBCAN_VEHICLE_ENGINE] /
     * [com.mengbo.mbCan.defines.MBCanDataType.eMBCAN_VEHICLE_ENGINE_GEAR] ([MBCanVehicleEngine]; `fs` is vendor field name, may correlate to RPM on HU).
     */
    fun peekMbCanMotionDebugLine(): String {
        if (availabilityRef.get() !is MbCanAvailability.Available) return "mbCAN_motion=na"
        val inst = engineInstance ?: return "mbCAN_motion=no_inst"
        val getMbCanData = getMbCanDataMethod ?: return "mbCAN_motion=no_method"
        return try {
            withNativeLock {
                val spdCls = getCachedClass("com.mengbo.mbCan.entity.MBCanVehicleSpeed")
                    ?: return "mbCAN_motion=no_spd_cls"
                val spdObj = getMbCanData.invoke(inst, 1, spdCls)
                val speedStr =
                    if (spdObj != null) {
                        val s = getCachedZeroArgMethod(spdCls, "getSpeed")?.invoke(spdObj) as Float
                        val ok = getCachedZeroArgMethod(spdCls, "getSpeedValidSts")?.invoke(spdObj) as Byte
                        "mbCAN_dt1_spd=$s ok=$ok"
                    } else {
                        "mbCAN_dt1_spd=null"
                    }
                val engCls = getCachedClass("com.mengbo.mbCan.entity.MBCanVehicleEngine")
                    ?: return "mbCAN_motion=no_eng_cls"
                fun fmtEng(prefix: String, dataType: Int): String {
                    val engObj = getMbCanData.invoke(inst, dataType, engCls)
                    return if (engObj != null) {
                        val fs = getCachedZeroArgMethod(engCls, "getfSpeed")?.invoke(engObj) as Float
                        val tmp = getCachedZeroArgMethod(engCls, "getfTemperture")?.invoke(engObj) as Float
                        val st = getCachedZeroArgMethod(engCls, "getStatus")?.invoke(engObj) as Byte
                        val dsp = getCachedZeroArgMethod(engCls, "getnDisplayVehiceSpeed")?.invoke(engObj) as Short
                        "${prefix}fs=$fs tmp=$tmp st=$st dsp=$dsp"
                    } else {
                        "${prefix}null"
                    }
                }
                val eng22 = fmtEng("mbCAN_dt22_eng ", 22)
                val eng29 = fmtEng("mbCAN_dt29_eg ", 29)
                listOf(speedStr, eng22, eng29).joinToString(" | ")
            }
        } catch (t: Throwable) {
            "mbCAN_motion_err=${t.javaClass.simpleName}:${t.message}"
        }
    }

    /**
     * Registers [IMBHardKeyListener] for steering wheel / hardware key events.
     */
    @Synchronized
    fun ensureHardKeyListener() {
        if (hardKeyListenerProxy != null) return
        if (ensureInitialized() !is MbCanAvailability.Available) return
        val inst = engineInstance ?: return
        val iface = getCachedClass("com.mengbo.mbCan.interfaces.IMBHardKeyListener") ?: return
        val loader = iface.classLoader ?: return
        val handler = InvocationHandler { proxy: Any?, method: Method, args: Array<out Any?>? ->
            runCatching {
                when (method.name) {
                    "equals" -> return@InvocationHandler (args?.getOrNull(0) === proxy)
                    "hashCode" -> return@InvocationHandler System.identityHashCode(proxy)
                    "toString" -> return@InvocationHandler "MbCanHardKeyListenerProxy"
                    "onHardKey" -> {
                        vad.dashing.tbox.DclLogRecorder.recordCanRx()
                        if (args != null && args.size >= 3) {
                            val keyCode = (args[0] as? Number)?.toInt() ?: 0
                            val keyAction = (args[1] as? Number)?.toInt() ?: 0
                            val extra = (args[2] as? Number)?.toByte() ?: 0
                            CcsRememberedSetpoint.onHardKey(keyCode, keyAction, extra.toInt())
                            hardKeyCallback?.invoke(keyCode, keyAction, extra)
                        }
                    }
                }
            }
            defaultProxyReturn(method.returnType)
        }
        val proxy = Proxy.newProxyInstance(loader, arrayOf(iface), handler)
        hardKeyListenerProxy = proxy
        try {
            withNativeLock {
                registHardKeyListenerMethod?.invoke(inst, proxy)
            }
            Log.i(LOG_TAG, "ensureHardKeyListener: registered IMBHardKeyListener")
        } catch (t: Throwable) {
            Log.w(LOG_TAG, "ensureHardKeyListener failed: ${t.message}")
            hardKeyListenerProxy = null
        }
    }

    @Synchronized
    fun setHardKeyCallback(callback: ((keyCode: Int, keyAction: Int, extra: Byte) -> Unit)?) {
        hardKeyCallback = callback
        ensureHardKeyListener()
    }

    @Synchronized
    private fun unregisterHardKeyListener() {
        val inst = engineInstance
        if (inst != null && hardKeyListenerProxy != null) {
            try {
                withNativeLock {
                    unRegistHardKeyListenerMethod?.invoke(inst)
                }
                Log.i(LOG_TAG, "unregisterHardKeyListener: unregistered IMBHardKeyListener")
            } catch (_: Throwable) {
            }
        }
        hardKeyListenerProxy = null
    }

    @Synchronized
    fun syncGaspedStatusListener(active: Boolean = true) {
        unregisterGaspedStatusListener()
        if (!active) return
        if (gaspedStatusListenerProxy != null) return
        if (ensureInitialized() !is MbCanAvailability.Available) return
        val inst = engineInstance ?: return
        val iface = getCachedClass("com.mengbo.mbCan.interfaces.IMBCanVehicleGaspedStatusCallback") ?: return
        val loader = iface.classLoader ?: return
        val register = registGaspedStatusListenerMethod ?: return
        val handler = InvocationHandler { proxy: Any?, method: Method, args: Array<out Any?>? ->
            runCatching {
                when (method.name) {
                    "equals" -> return@InvocationHandler (args?.getOrNull(0) === proxy)
                    "hashCode" -> return@InvocationHandler System.identityHashCode(proxy)
                    "toString" -> return@InvocationHandler "MbCanGaspedStatusListenerProxy"
                    "onVehicleGaspedStatus" -> {
                        vad.dashing.tbox.DclLogRecorder.recordCanRx()
                        if (args != null && args.isNotEmpty()) {
                            val info = args[0]
                            if (info != null) {
                                val cruiseStatus = runCatching {
                                    (getCachedZeroArgMethod(info.javaClass, "getnCruiseControlStatus")?.invoke(info) as? Number)?.toInt()?.and(0xFF)
                                }.getOrNull()
                                if (cruiseStatus != null) {
                                    CanDataRepository.updateCcsCruiseStatus(cruiseStatus)
                                }
                                val gasPedalPercent = runCatching {
                                    val raw = (getCachedZeroArgMethod(
                                        info.javaClass,
                                        "getfGasPedalPosition",
                                    )?.invoke(info) as? Number)?.toFloat()
                                    val invalid = (getCachedZeroArgMethod(
                                        info.javaClass,
                                        "getnGasPedalPositionInvalidData",
                                    )?.invoke(info) as? Number)?.toInt()?.and(0xFF)
                                    if (raw == null || !raw.isFinite()) {
                                        null
                                    } else if (invalid != null && invalid != 0) {
                                        null
                                    } else {
                                        raw.coerceIn(0f, 100f)
                                    }
                                }.getOrNull()
                                CanDataRepository.updateGasPedalPositionPercent(gasPedalPercent)
                            }
                        }
                    }
                }
            }
            defaultProxyReturn(method.returnType)
        }
        val proxy = Proxy.newProxyInstance(loader, arrayOf(iface), handler)
        gaspedStatusListenerProxy = proxy
        try {
            withNativeLock {
                register.invoke(inst, proxy)
            }
            Log.i(LOG_TAG, "syncGaspedStatusListener: registered IMBCanVehicleGaspedStatusCallback")
        } catch (t: Throwable) {
            Log.w(LOG_TAG, "syncGaspedStatusListener failed: ${t.message}")
            gaspedStatusListenerProxy = null
        }
    }

    @Synchronized
    private fun unregisterGaspedStatusListener() {
        val inst = engineInstance
        val unregister = unRegistGaspedStatusListenerMethod
        if (inst != null && gaspedStatusListenerProxy != null && unregister != null) {
            try {
                withNativeLock {
                    unregister.invoke(inst)
                }
                Log.i(LOG_TAG, "unregisterGaspedStatusListener: unregistered IMBCanVehicleGaspedStatusCallback")
            } catch (_: Throwable) {
            }
        }
        gaspedStatusListenerProxy = null
    }

    @Synchronized
    fun ensureVehicleListener() {
        if (vehicleListenerProxy != null) return
        if (ensureInitialized() !is MbCanAvailability.Available) return
        val inst = engineInstance ?: return
        val iface = getCachedClass("com.mengbo.mbCan.interfaces.IMBVehicleListener") ?: return
        val loader = iface.classLoader ?: return
        val handler = InvocationHandler { proxy: Any?, method: Method, args: Array<out Any?>? ->
            runCatching {
                when (method.name) {
                    "equals" -> return@InvocationHandler (args?.getOrNull(0) === proxy)
                    "hashCode" -> return@InvocationHandler System.identityHashCode(proxy)
                    "toString" -> return@InvocationHandler "MbCanVehicleListenerProxy"
                    "onVehicleTurnLightChange" -> {
                        vad.dashing.tbox.DclLogRecorder.recordCanRx()
                        if (args != null && args.size >= 2) {
                            val left = (args[0] as? Number)?.toByte() ?: 0
                            val right = (args[1] as? Number)?.toByte() ?: 0
                            vad.dashing.tbox.DclLogRecorder.log("TURN_SIGNAL", "left=$left right=$right")
                            Log.d(LOG_TAG, "onVehicleTurnLightChange: left=$left right=$right")
                            turnLightCallback?.invoke(left, right)
                        }
                    }
                    "onSpeed" -> {
                        vad.dashing.tbox.DclLogRecorder.recordCanRx()
                        val spd = (args?.getOrNull(0) as? Number)?.toFloat()
                        if (spd != null) {
                            forwardVehicleSpeedPush(spd)
                        }
                    }
                    "onGear" -> {
                        vad.dashing.tbox.DclLogRecorder.recordCanRx()
                        val gearRaw = (args?.getOrNull(1) as? Number)?.toInt()
                        if (gearRaw != null) {
                            MbCanRepository.scheduleHuGearPush(gearRaw, validSts = null, source = "vehicle_cb")
                        }
                    }
                    "onSteeringWheel" -> {
                        vad.dashing.tbox.DclLogRecorder.recordCanRx()
                        val angle = (args?.getOrNull(0) as? Number)?.toFloat()
                        if (angle != null) {
                            vad.dashing.tbox.CanDataRepository.updateSteerAngle(angle)
                        }
                    }
                }
            }
            defaultProxyReturn(method.returnType)
        }
        val proxy = Proxy.newProxyInstance(loader, arrayOf(iface), handler)
        vehicleListenerProxy = proxy
        try {
            withNativeLock {
                registVehicleListenerMethod?.invoke(inst, proxy)
            }
            Log.i(LOG_TAG, "ensureVehicleListener: registered IMBVehicleListener")
        } catch (t: Throwable) {
            Log.w(LOG_TAG, "ensureVehicleListener failed: ${t.message}")
            vehicleListenerProxy = null
        }
    }

    /**
     * Registers [com.mengbo.mbCan.interfaces.IMBVehicleListener] for turn signal events.
     */
    @Synchronized
    fun setTurnLightCallback(callback: ((left: Byte, right: Byte) -> Unit)?) {
        turnLightCallback = callback
        if (callback == null) {
            // Keep IMBVehicleListener registered: it also serves onSpeed and onSteeringWheel.
            return
        }
        ensureVehicleListener()
    }

    @Synchronized
    private fun unregisterVehicleListener() {
        val inst = engineInstance
        if (inst != null && vehicleListenerProxy != null) {
            try {
                withNativeLock {
                    unRegistVehicleListenerMethod?.invoke(inst)
                }
                Log.i(LOG_TAG, "unregisterVehicleListener: unregistered IMBVehicleListener")
            } catch (_: Throwable) {
            }
        }
        vehicleListenerProxy = null
    }
}
