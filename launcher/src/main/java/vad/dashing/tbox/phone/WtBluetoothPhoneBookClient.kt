package vad.dashing.tbox.phone

import android.content.Context
import android.os.DeadObjectException
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import dalvik.system.PathClassLoader
import vad.dashing.tbox.DclLogRecorder
import java.lang.reflect.Field
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method

/**
 * Direct in-process Binder client for Android 9's stock `wt.bluetooth` service
 * (`com.wt.wtbtservice`, `com.openos.bluetoothexp.entity.IBluetoothInterface$Stub`).
 *
 * Works from an ordinary app UID without local ADB, shell uid 2000, or `ActivityThread.systemMain()`.
 * Caches the [PathClassLoader] and Stub class once per APK path (~60 ms first load, ~10–17 ms per read).
 * Never logs contact names or phone numbers.
 */
internal object WtBluetoothPhoneBookClient {
    private const val TAG = "WtBtClient"
    private const val SERVICE_NAME = "wt.bluetooth"
    private const val PACKAGE_NAME = "com.wt.wtbtservice"
    private const val STUB_CLASS = "com.openos.bluetoothexp.entity.IBluetoothInterface\$Stub"

    const val RELOAD_TIMEOUT_MS = 30_000L
    const val RELOAD_POLL_MS = 500L
    const val RELOAD_NO_CHANGE_GRACE_MS = 3_000L

    private val lock = Any()
    private var cachedApkPath: String? = null
    private var cachedLoader: PathClassLoader? = null
    private var cachedStubClass: Class<*>? = null
    private var cachedBinder: IBinder? = null
    private var cachedApi: Any? = null

    @Volatile
    private var lastApiFailureReason: String? = null

    sealed interface ReadOutcome {
        data class Success(
            val rawContacts: List<RawBtContactRow>,
            val rawCallLogs: List<RawBtCallLogRow>,
            val callLogError: String?,
        ) : ReadOutcome

        data class Failure(
            val error: PhoneBookSyncError,
            val detail: String? = null,
        ) : ReadOutcome
    }

    sealed interface ReloadOutcome {
        data class Completed(val observedTransition: Boolean = true) : ReloadOutcome
        data class Failure(
            val error: PhoneBookSyncError,
            val detail: String? = null,
        ) : ReloadOutcome
    }

    /**
     * Checks live HFP connection state on `wt.bluetooth`.
     * Returns `null` when the service is unavailable.
     */
    fun isHeadsetClientConnected(context: Context): Boolean? {
        val api = getApi(context) ?: return null
        return try {
            tryBoolCall(api, "isHeadsetClientConnected")
        } catch (t: Throwable) {
            if (isDeadBinder(t)) resetApiBinding()
            null
        }
    }

    /**
     * Direct call-control wrappers on `wt.bluetooth` (`IBluetoothInterface`), verified on X50 A9.
     * Returns `false` when the binder is unavailable or rejected the call.
     */
    fun acceptCall(context: Context, flag: Int = 0): Boolean =
        invokeBoolWithArgs(context, "acceptCall", arrayOf(Int::class.javaPrimitiveType!!), flag) == true

    fun rejectCall(context: Context): Boolean {
        val api = getApi(context) ?: return false
        return try {
            tryBoolCall(api, "rejectCall") == true
        } catch (t: Throwable) {
            if (isDeadBinder(t)) resetApiBinding()
            false
        }
    }

    fun hangUpCall(context: Context, number: String): Boolean =
        invokeBoolWithArgs(context, "hangUpCall", arrayOf(String::class.java), number) == true

    fun dialCall(context: Context, number: String): Boolean =
        invokeBoolWithArgs(context, "dialCall", arrayOf(String::class.java), number) == true

    fun sendDtmf(context: Context, digit: String): Boolean =
        invokeBoolWithArgs(context, "sendDtmf", arrayOf(String::class.java), digit) == true

    fun isMicMuted(context: Context): Boolean? {
        val api = getApi(context) ?: return null
        return try {
            tryBoolCall(api, "isMicMuted")
        } catch (t: Throwable) {
            if (isDeadBinder(t)) resetApiBinding()
            null
        }
    }

    fun setMicMute(context: Context, muted: Boolean): Boolean =
        invokeBoolWithArgs(context, "setMicMute", arrayOf(Boolean::class.javaPrimitiveType!!), muted) == true

    fun isAudioInHost(context: Context): Boolean? {
        val api = getApi(context) ?: return null
        return try {
            tryBoolCall(api, "isAudioInHost")
        } catch (t: Throwable) {
            if (isDeadBinder(t)) resetApiBinding()
            null
        }
    }

    fun setAudioInHost(context: Context, inHost: Boolean): Boolean =
        invokeBoolWithArgs(context, "setAudioInHost", arrayOf(Boolean::class.javaPrimitiveType!!), inHost) == true

    private fun invokeBoolWithArgs(
        context: Context,
        methodName: String,
        paramTypes: Array<Class<*>>,
        vararg args: Any?,
    ): Boolean? {
        val api = getApi(context) ?: return null
        return try {
            val method = api.javaClass.getMethod(methodName, *paramTypes)
            method.invoke(api, *args) as? Boolean
        } catch (t: Throwable) {
            if (isDeadBinder(t)) resetApiBinding()
            null
        }
    }

    /**
     * Read-only fetch of contacts and call logs.
     * Never calls `setAutoSyncPhoneBook`, `onlyPullCallLog`, or `startDownload`.
     */
    fun readPhoneBook(context: Context): ReadOutcome {
        val api = getApi(context)
            ?: return ReadOutcome.Failure(
                PhoneBookSyncError.SERVICE_UNAVAILABLE,
                serviceUnavailableDetail(),
            )
        return try {
            if (tryBoolCall(api, "isHeadsetClientConnected") == false) {
                return ReadOutcome.Failure(PhoneBookSyncError.NO_PHONE)
            }
            val downloadedBefore = tryBoolCall(api, "isPhoneBookDownloaded")
            val syncStateBefore = tryIntCall(api, "getPhoneContactSyncState")
            if (!PhoneBookLogic.a9BookReady(downloadedBefore, syncStateBefore)) {
                return ReadOutcome.Failure(
                    PhoneBookSyncError.NOT_DOWNLOADED,
                    "downloaded=$downloadedBefore syncState=$syncStateBefore",
                )
            }

            val sizeBefore = tryIntCall(api, "getContactSize") ?: -1
            val rawContactItems = (invokeNoArg(api, "getContacts") as? List<*>).orEmpty()
            val contacts = rawContactItems.mapNotNull(::mapContactItem)

            // Re-verify readiness and row count after reading to reject mid-sync snapshots.
            val hfpAfter = tryBoolCall(api, "isHeadsetClientConnected") != false
            val downloadedAfter = tryBoolCall(api, "isPhoneBookDownloaded")
            val syncStateAfter = tryIntCall(api, "getPhoneContactSyncState")
            val sizeAfter = tryIntCall(api, "getContactSize") ?: -1
            if (!PhoneBookLogic.a9SnapshotConsistent(
                    hfpAfter = hfpAfter,
                    downloadedAfter = downloadedAfter,
                    syncStateAfter = syncStateAfter,
                    sizeBefore = sizeBefore,
                    sizeAfter = sizeAfter,
                    rowCount = rawContactItems.size,
                )
            ) {
                val err = if (!hfpAfter) {
                    PhoneBookSyncError.NO_PHONE
                } else {
                    PhoneBookSyncError.NOT_DOWNLOADED
                }
                return ReadOutcome.Failure(
                    err,
                    "before=$sizeBefore after=$sizeAfter rows=${rawContactItems.size} " +
                        "downloaded=$downloadedAfter syncState=$syncStateAfter",
                )
            }

            val (callLogs, callLogError) = readCallLogsSafe(api)
            ReadOutcome.Success(
                rawContacts = contacts,
                rawCallLogs = callLogs,
                callLogError = callLogError,
            )
        } catch (t: Throwable) {
            if (isDeadBinder(t)) resetApiBinding()
            ReadOutcome.Failure(PhoneBookSyncError.UNKNOWN, describeError(t))
        }
    }

    /**
     * Requests a stock phone book reload via `setAutoSyncPhoneBook(true)` and waits until
     * a reload cycle is observed and finishes (`downloaded == true && syncState == 2`),
     * or until [noChangeGraceMs] elapses with the book remaining ready (fast/unchanged reload).
     */
    fun triggerReloadAndWait(
        context: Context,
        timeoutMs: Long = RELOAD_TIMEOUT_MS,
        pollMs: Long = RELOAD_POLL_MS,
        noChangeGraceMs: Long = RELOAD_NO_CHANGE_GRACE_MS,
    ): ReloadOutcome {
        val api = getApi(context)
            ?: return ReloadOutcome.Failure(
                PhoneBookSyncError.SERVICE_UNAVAILABLE,
                serviceUnavailableDetail(),
            )
        return try {
            if (tryBoolCall(api, "isHeadsetClientConnected") == false) {
                return ReloadOutcome.Failure(PhoneBookSyncError.NO_PHONE)
            }
            val beforeSize = tryIntCall(api, "getContactSize") ?: -1
            val method = api.javaClass.getMethod("setAutoSyncPhoneBook", Boolean::class.javaPrimitiveType)
            val accepted = method.invoke(api, true)
            if (accepted != true) {
                return ReloadOutcome.Failure(
                    PhoneBookSyncError.SYNC_REJECTED,
                    "setAutoSyncPhoneBook(true) returned $accepted",
                )
            }

            val startMs = SystemClock.elapsedRealtime()
            val deadline = startMs + timeoutMs
            var sawReload = false
            var lastSize = beforeSize
            var lastDownloaded: Boolean? = null
            var lastSyncState: Int? = null
            while (SystemClock.elapsedRealtime() < deadline) {
                Thread.sleep(pollMs)
                if (tryBoolCall(api, "isHeadsetClientConnected") == false) {
                    return ReloadOutcome.Failure(PhoneBookSyncError.NO_PHONE)
                }
                lastSize = tryIntCall(api, "getContactSize") ?: -1
                lastDownloaded = tryBoolCall(api, "isPhoneBookDownloaded")
                lastSyncState = tryIntCall(api, "getPhoneContactSyncState")
                if (PhoneBookLogic.a9SawReload(beforeSize, lastSize, lastDownloaded, lastSyncState)) {
                    sawReload = true
                }
                if (PhoneBookLogic.a9ReloadComplete(sawReload, lastDownloaded, lastSyncState)) {
                    return ReloadOutcome.Completed(observedTransition = true)
                }
                val elapsedMs = SystemClock.elapsedRealtime() - startMs
                if (PhoneBookLogic.a9ReloadSettledWithoutTransition(
                        sawReload = sawReload,
                        elapsedMs = elapsedMs,
                        graceMs = noChangeGraceMs,
                        downloaded = lastDownloaded,
                        syncState = lastSyncState,
                    )
                ) {
                    return ReloadOutcome.Completed(observedTransition = false)
                }
            }
            ReloadOutcome.Failure(
                PhoneBookSyncError.SYNC_TIMEOUT,
                "size=$lastSize downloaded=$lastDownloaded syncState=$lastSyncState sawReload=$sawReload",
            )
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            ReloadOutcome.Failure(PhoneBookSyncError.SYNC_TIMEOUT, "Interrupted")
        } catch (t: Throwable) {
            if (isDeadBinder(t)) resetApiBinding()
            ReloadOutcome.Failure(PhoneBookSyncError.UNKNOWN, describeError(t))
        }
    }

    private fun readCallLogsSafe(api: Any): Pair<List<RawBtCallLogRow>, String?> {
        return try {
            val syncStateBefore = tryIntCall(api, "getCallLogsSyncState")
            if (!PhoneBookLogic.a9CallLogsReady(syncStateBefore)) {
                return emptyList<RawBtCallLogRow>() to "syncState=$syncStateBefore"
            }
            val sizeBefore = tryIntCall(api, "getCallLogSize") ?: -1
            val rawItems = (invokeNoArg(api, "getCallLogs") as? List<*>).orEmpty()
            val syncStateAfter = tryIntCall(api, "getCallLogsSyncState")
            val sizeAfter = tryIntCall(api, "getCallLogSize") ?: -1
            if (!PhoneBookLogic.a9CallLogsConsistent(
                    syncStateAfter = syncStateAfter,
                    sizeBefore = sizeBefore,
                    sizeAfter = sizeAfter,
                    rowCount = rawItems.size,
                )
            ) {
                return emptyList<RawBtCallLogRow>() to
                    "before=$sizeBefore after=$sizeAfter rows=${rawItems.size} syncState=$syncStateAfter"
            }
            rawItems.mapNotNull(::mapCallLogItem) to null
        } catch (t: Throwable) {
            if (isDeadBinder(t)) resetApiBinding()
            emptyList<RawBtCallLogRow>() to describeError(t)
        }
    }

    private fun mapContactItem(item: Any?): RawBtContactRow? {
        if (item == null) return null
        return RawBtContactRow(
            contactName = readString(item, "contactName", "getContactName"),
            phoneNumber = readString(item, "phoneNumber", "getPhoneNumber"),
            stripSeparatorsNumber = readString(item, "stripSeparatorsNumber", "getStripSeparatorsNumber"),
            nameLetter = readString(item, "nameLetter", "getNameLetter"),
            firstLetter = readString(item, "firstLetter", "getFirstLetter"),
        )
    }

    private fun mapCallLogItem(item: Any?): RawBtCallLogRow? {
        if (item == null) return null
        val timeMember = readMember(item, "phoneTime", "getPhoneTime")
        val timeMillis = when (timeMember) {
            is Number -> timeMember.toLong().takeIf { it > 0L }
            else -> null
        }
        val timeString = when (timeMember) {
            null -> ""
            is Number -> timeMember.toLong().toString()
            else -> timeMember.toString()
        }
        return RawBtCallLogRow(
            callLogName = readString(item, "callLogName", "getCallLogName"),
            phoneNumber = readString(item, "phoneNumber", "getPhoneNumber"),
            callLogType = readCallLogType(item),
            phoneTime = timeString,
            stripSeparatorsNumber = readString(item, "stripSeparatorsNumber", "getStripSeparatorsNumber"),
            phoneTimeMillis = timeMillis,
        )
    }

    private fun getApi(context: Context): Any? {
        synchronized(lock) {
            val (binder, binderErr) = fetchBinder()
            if (binder == null) {
                return recordApiFailure(binderErr ?: "ServiceManager.getService($SERVICE_NAME) returned null")
            }
            if (!binder.isBinderAlive) {
                resetApiBindingLocked()
                return recordApiFailure("binder for $SERVICE_NAME is not alive")
            }
            val apkPath = try {
                context.applicationContext.packageManager.getApplicationInfo(PACKAGE_NAME, 0).sourceDir
            } catch (t: Throwable) {
                return recordApiFailure("getApplicationInfo($PACKAGE_NAME) failed: ${describeError(t)}")
            }
            if (apkPath.isNullOrBlank()) {
                return recordApiFailure("empty sourceDir for $PACKAGE_NAME")
            }

            if (cachedApi != null && cachedBinder === binder && cachedApkPath == apkPath) {
                return cachedApi
            }

            val stubClass = if (cachedStubClass != null && cachedApkPath == apkPath) {
                cachedStubClass
            } else {
                val loadedStub = try {
                    val loader = PathClassLoader(apkPath, WtBluetoothPhoneBookClient::class.java.classLoader)
                    val cls = Class.forName(STUB_CLASS, true, loader)
                    cachedApkPath = apkPath
                    cachedLoader = loader
                    cachedStubClass = cls
                    cls
                } catch (t: Throwable) {
                    return recordApiFailure("load $STUB_CLASS failed: ${describeError(t)} apk=$apkPath")
                }
                loadedStub
            } ?: return recordApiFailure("cached Stub class is null")

            val api = try {
                stubClass.getMethod("asInterface", IBinder::class.java).invoke(null, binder)
            } catch (t: Throwable) {
                return recordApiFailure("asInterface failed: ${describeError(t)}")
            } ?: return recordApiFailure("asInterface returned null")

            cachedBinder = binder
            cachedApi = api
            if (lastApiFailureReason != null) {
                Log.i(TAG, "$SERVICE_NAME bound successfully (apk=$apkPath)")
                DclLogRecorder.log("PHONEBOOK", "$SERVICE_NAME bound successfully")
                lastApiFailureReason = null
            }
            return api
        }
    }

    private fun serviceUnavailableDetail(): String =
        lastApiFailureReason?.let { "$SERVICE_NAME unavailable: $it" } ?: "$SERVICE_NAME unavailable"

    private fun recordApiFailure(reason: String): Nothing? {
        val changed = lastApiFailureReason != reason
        lastApiFailureReason = reason
        if (changed) {
            Log.w(TAG, "$SERVICE_NAME unavailable: $reason")
            DclLogRecorder.log("PHONEBOOK", "$SERVICE_NAME bind failed: $reason")
        }
        return null
    }

    private fun resetApiBinding() {
        synchronized(lock) {
            resetApiBindingLocked()
        }
    }

    private fun resetApiBindingLocked() {
        cachedBinder = null
        cachedApi = null
    }

    private fun fetchBinder(): Pair<IBinder?, String?> = try {
        val raw = Class.forName("android.os.ServiceManager")
            .getMethod("getService", String::class.java)
            .invoke(null, SERVICE_NAME)
        val binder = raw as? IBinder
        if (binder != null) {
            binder to null
        } else {
            val detail = if (raw == null) {
                "ServiceManager.getService($SERVICE_NAME) returned null"
            } else {
                "ServiceManager.getService($SERVICE_NAME) returned ${raw.javaClass.name}"
            }
            null to detail
        }
    } catch (t: Throwable) {
        null to "ServiceManager.getService($SERVICE_NAME) failed: ${describeError(t)}"
    }

    private fun findMethod(type: Class<*>, name: String): Method? =
        try {
            type.getMethod(name)
        } catch (_: NoSuchMethodException) {
            null
        }

    private fun invokeNoArg(target: Any, name: String): Any? =
        target.javaClass.getMethod(name).invoke(target)

    private fun tryBoolCall(target: Any, name: String): Boolean? {
        val method = findMethod(target.javaClass, name) ?: return null
        val value = method.invoke(target)
        return value as? Boolean
    }

    private fun tryIntCall(target: Any, name: String): Int? {
        val method = findMethod(target.javaClass, name) ?: return null
        val value = method.invoke(target)
        return (value as? Number)?.toInt()
    }

    private fun readMember(target: Any, fieldName: String, getterName: String): Any? {
        val cls = target.javaClass
        findMethod(cls, getterName)?.let { getter ->
            runCatching { return getter.invoke(target) }
        }
        runCatching { return cls.getField(fieldName).get(target) }
        var current: Class<*>? = cls
        while (current != null && current != Any::class.java) {
            try {
                val field: Field = current.getDeclaredField(fieldName)
                field.isAccessible = true
                return field.get(target)
            } catch (_: NoSuchFieldException) {
                current = current.superclass
            } catch (_: Throwable) {
                break
            }
        }
        return null
    }

    private fun readString(target: Any, fieldName: String, getterName: String): String =
        readMember(target, fieldName, getterName)?.toString().orEmpty()

    private fun readCallLogType(target: Any): Int =
        when (val value = readMember(target, "callLogType", "getCallLogType")) {
            is Number -> value.toInt()
            is String -> value.trim().toIntOrNull() ?: 0
            else -> 0
        }

    private fun isDeadBinder(t: Throwable): Boolean {
        var current: Throwable? = t
        while (current != null) {
            if (current is DeadObjectException) return true
            current = if (current is InvocationTargetException) current.targetException else current.cause
        }
        return false
    }

    private fun describeError(t: Throwable): String {
        val root = (t as? InvocationTargetException)?.targetException ?: t.cause ?: t
        val msg = root.message?.takeIf { it.isNotBlank() }
        return root.javaClass.simpleName + (msg?.let { ": $it" } ?: "")
    }
}
