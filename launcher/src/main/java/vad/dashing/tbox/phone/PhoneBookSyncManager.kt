package vad.dashing.tbox.phone

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.adb.LocalAdbClient
import vad.dashing.tbox.adb.LocalAdbErrorKind
import vad.dashing.tbox.adb.LocalAdbException
import vad.dashing.tbox.connectivity.BluetoothController

/**
 * Coordinates read-only synchronization of contacts and call logs from `wt.bluetooth`
 * via the local ADB (`127.0.0.1:5555`) client and `assets/btcontacts.dex`.
 */
internal object PhoneBookSyncManager {
    private const val TAG = "PhoneBookSync"
    private const val HELPER_ASSET = "btcontacts.dex"
    private const val HELPER_REMOTE_PATH = "/data/local/tmp/btcontacts.dex"
    private const val HELPER_MAIN_CLASS = "WtBluetoothDumpHelper"
    private const val SHELL_TIMEOUT_MS = 25_000L

    private val syncMutex = Mutex()
    private val _state = MutableStateFlow<PhoneBookSyncState>(PhoneBookSyncState.Idle)
    val stateFlow: StateFlow<PhoneBookSyncState> = _state.asStateFlow()

    suspend fun sync(context: Context): PhoneBookSnapshot? {
        if (!syncMutex.tryLock()) {
            return null
        }
        val appCtx = context.applicationContext
        _state.value = PhoneBookSyncState.Syncing
        try {
            val result = withContext(Dispatchers.IO) {
                runSyncBlocking(appCtx)
            }
            PhoneBookStore.save(appCtx, result)
            _state.value = PhoneBookSyncState.Idle
            val msg = "Synced ${result.contacts.size} contacts (${result.rawContactRows} rows), " +
                "${result.callLogs.size} call logs" +
                (result.callLogError?.let { ", callLogError=$it" } ?: "")
            Log.i(TAG, msg)
            DclLogRecorder.log("PHONEBOOK", msg)
            return result
        } catch (e: PhoneBookSyncException) {
            Log.w(TAG, "Phone book sync failed (${e.kind}): ${e.message}", e)
            DclLogRecorder.log("PHONEBOOK", "sync failed kind=${e.kind} msg=${e.message}")
            _state.value = PhoneBookSyncState.Error(e.kind, e.detail)
            return null
        } catch (e: LocalAdbException) {
            val mapped = when (e.kind) {
                LocalAdbErrorKind.UNAVAILABLE -> PhoneBookSyncError.ADB_UNAVAILABLE
                LocalAdbErrorKind.AUTH_REQUIRED -> PhoneBookSyncError.ADB_AUTH_REQUIRED
                LocalAdbErrorKind.FAILED -> PhoneBookSyncError.ADB_FAILED
            }
            Log.w(TAG, "Local ADB error (${e.kind}): ${e.message}", e)
            DclLogRecorder.log("PHONEBOOK", "adb failed kind=${e.kind} msg=${e.message}")
            _state.value = PhoneBookSyncState.Error(mapped, e.message)
            return null
        } catch (e: Exception) {
            Log.w(TAG, "Unexpected phone book sync error", e)
            DclLogRecorder.log("PHONEBOOK", "sync exception: ${e.message}")
            _state.value = PhoneBookSyncState.Error(PhoneBookSyncError.UNKNOWN, e.message)
            return null
        } finally {
            syncMutex.unlock()
        }
    }

    private fun runSyncBlocking(context: Context): PhoneBookSnapshot {
        val dexBytes = context.assets.open(HELPER_ASSET).use { it.readBytes() }
        val rawOutput = LocalAdbClient.connect(context).use { adb ->
            adb.pushFile(remotePath = HELPER_REMOTE_PATH, bytes = dexBytes)
            val command = "CLASSPATH=$HELPER_REMOTE_PATH app_process /system/bin $HELPER_MAIN_CLASS"
            adb.shell(command, timeoutMs = SHELL_TIMEOUT_MS)
        }
        val parsed = when (val res = PhoneBookLogic.parseHelperOutput(rawOutput)) {
            is PhoneBookLogic.DumpParseResult.Success -> res
            is PhoneBookLogic.DumpParseResult.Failure -> {
                throw PhoneBookSyncException(res.error, res.detail)
            }
        }
        val connectedDevice = BluetoothController.snapshot.value.connected.firstOrNull()
        val contacts = PhoneBookLogic.groupContacts(parsed.rawContacts)
        val callLogs = PhoneBookLogic.mapCallLogs(parsed.rawCallLogs)
        return PhoneBookSnapshot(
            contacts = contacts,
            callLogs = callLogs,
            syncedAtMs = System.currentTimeMillis(),
            rawContactRows = parsed.rawContacts.size,
            deviceAddress = connectedDevice?.address,
            deviceName = connectedDevice?.name,
            callLogError = parsed.callLogError,
        )
    }

    private class PhoneBookSyncException(
        val kind: PhoneBookSyncError,
        val detail: String?,
    ) : RuntimeException(detail ?: kind.name)
}
