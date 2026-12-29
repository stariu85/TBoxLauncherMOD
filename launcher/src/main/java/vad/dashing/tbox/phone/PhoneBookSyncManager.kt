package vad.dashing.tbox.phone

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.connectivity.BluetoothController

/**
 * Coordinates direct in-process synchronization of contacts and call logs from Android 9's
 * stock `wt.bluetooth` binder (`com.wt.wtbtservice`).
 *
 * - Read path (`sync`, `ensureFreshOnOpen`, `loadFreshContactsForAssistant`) is strictly read-only.
 * - Reload path (`reloadFromPhone`) explicitly calls `setAutoSyncPhoneBook(true)` and waits for a
 *   complete reload cycle before re-reading.
 * - Never logs contact names or phone numbers.
 */
internal object PhoneBookSyncManager {
    private const val TAG = "PhoneBookSync"
    private const val TRANSIENT_RETRY_DELAY_MS = 400L

    private val syncMutex = Mutex()
    private val _state = MutableStateFlow<PhoneBookSyncState>(PhoneBookSyncState.Idle)
    val stateFlow: StateFlow<PhoneBookSyncState> = _state.asStateFlow()

    /**
     * Fast read-only refresh from `wt.bluetooth` (no phone-book reload request).
     */
    suspend fun sync(context: Context): PhoneBookSnapshot? {
        if (!syncMutex.tryLock()) {
            return null
        }
        val appCtx = context.applicationContext
        _state.value = PhoneBookSyncState.Reading
        try {
            return readAndPersistLocked(appCtx, allowTransientRetry = true)
        } finally {
            syncMutex.unlock()
        }
    }

    /**
     * Requests the head unit to reload the phone book from the connected phone via
     * `setAutoSyncPhoneBook(true)`, waits for the reload cycle to finish, then reads it.
     */
    suspend fun reloadFromPhone(context: Context): PhoneBookSnapshot? {
        if (!syncMutex.tryLock()) {
            return null
        }
        val appCtx = context.applicationContext
        _state.value = PhoneBookSyncState.Reloading
        try {
            val reloadResult = withContext(Dispatchers.IO) {
                WtBluetoothPhoneBookClient.triggerReloadAndWait(appCtx)
            }
            when (reloadResult) {
                is WtBluetoothPhoneBookClient.ReloadOutcome.Completed -> {
                    _state.value = PhoneBookSyncState.Reading
                    return readAndPersistLocked(appCtx, allowTransientRetry = true)
                }

                is WtBluetoothPhoneBookClient.ReloadOutcome.Failure -> {
                    if (reloadResult.error == PhoneBookSyncError.NO_PHONE) {
                        PhoneBookStore.clear(appCtx)
                    }
                    logFailure("reload", reloadResult.error, reloadResult.detail)
                    _state.value = PhoneBookSyncState.Error(reloadResult.error, reloadResult.detail)
                    return null
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Unexpected phone book reload error", e)
            DclLogRecorder.log("PHONEBOOK", "reload exception: ${e.javaClass.simpleName}")
            _state.value = PhoneBookSyncState.Error(PhoneBookSyncError.UNKNOWN, e.message)
            return null
        } finally {
            syncMutex.unlock()
        }
    }

    /**
     * Validates live HFP connection and device match when opening the Phone Book tab.
     * Clears stale cache on disconnect or device switch and triggers a read-only refresh.
     */
    suspend fun ensureFreshOnOpen(context: Context) {
        val appCtx = context.applicationContext
        val cached = PhoneBookStore.ensureLoaded(appCtx)
        val hfpConnected = withContext(Dispatchers.IO) {
            WtBluetoothPhoneBookClient.isHeadsetClientConnected(appCtx)
        }
        if (hfpConnected == false) {
            if (cached != null) {
                PhoneBookStore.clear(appCtx)
            }
            _state.value = PhoneBookSyncState.Error(PhoneBookSyncError.NO_PHONE)
            return
        }
        if (hfpConnected == null) {
            return
        }
        val currentAddress = currentConnectedAddress()
        val deviceChanged = cached != null && isDeviceChanged(cached.deviceAddress, currentAddress)
        if (deviceChanged) {
            PhoneBookStore.clear(appCtx)
        }
        if (cached == null || deviceChanged) {
            sync(appCtx)
        }
    }

    /**
     * Returns contacts for voice assistant `call_contact` lookup.
     * Rejects stale data if HFP is disconnected or another phone is connected.
     * Falls back to cached snapshot when `wt.bluetooth` is unavailable (e.g. emulator / non-A9).
     */
    suspend fun loadFreshContactsForAssistant(context: Context): List<PhoneBookContact> {
        val appCtx = context.applicationContext
        val cached = PhoneBookStore.ensureLoaded(appCtx)
        val hfpConnected = withContext(Dispatchers.IO) {
            WtBluetoothPhoneBookClient.isHeadsetClientConnected(appCtx)
        }
        if (hfpConnected == false) {
            if (cached != null) {
                PhoneBookStore.clear(appCtx)
            }
            return emptyList()
        }
        if (hfpConnected == null) {
            return cached?.contacts.orEmpty()
        }
        val currentAddress = currentConnectedAddress()
        val deviceChanged = cached != null && isDeviceChanged(cached.deviceAddress, currentAddress)
        if (deviceChanged) {
            PhoneBookStore.clear(appCtx)
        }
        if (cached == null || deviceChanged) {
            val fresh = sync(appCtx)
            return fresh?.contacts.orEmpty()
        }
        // Quick read-only refresh keeps contact list aligned with stock wt.bluetooth (~10–17 ms).
        return sync(appCtx)?.contacts ?: cached.contacts
    }

    private suspend fun readAndPersistLocked(
        appCtx: Context,
        allowTransientRetry: Boolean,
    ): PhoneBookSnapshot? {
        return try {
            var outcome = withContext(Dispatchers.IO) {
                WtBluetoothPhoneBookClient.readPhoneBook(appCtx)
            }
            if (allowTransientRetry &&
                outcome is WtBluetoothPhoneBookClient.ReadOutcome.Failure &&
                outcome.error == PhoneBookSyncError.NOT_DOWNLOADED
            ) {
                delay(TRANSIENT_RETRY_DELAY_MS)
                outcome = withContext(Dispatchers.IO) {
                    WtBluetoothPhoneBookClient.readPhoneBook(appCtx)
                }
            }
            when (outcome) {
                is WtBluetoothPhoneBookClient.ReadOutcome.Success -> {
                    val connectedDevice = BluetoothController.snapshot.value.connected.firstOrNull()
                    val contacts = PhoneBookLogic.groupContacts(outcome.rawContacts)
                    val callLogs = PhoneBookLogic.mapCallLogs(outcome.rawCallLogs)
                    val snapshot = PhoneBookSnapshot(
                        contacts = contacts,
                        callLogs = callLogs,
                        syncedAtMs = System.currentTimeMillis(),
                        rawContactRows = outcome.rawContacts.size,
                        deviceAddress = connectedDevice?.address,
                        deviceName = connectedDevice?.name,
                        callLogError = outcome.callLogError,
                    )
                    PhoneBookStore.save(appCtx, snapshot)
                    _state.value = PhoneBookSyncState.Idle
                    val msg = "Read ${snapshot.contacts.size} contacts (${snapshot.rawContactRows} rows), " +
                        "${snapshot.callLogs.size} call logs" +
                        (snapshot.callLogError?.let { ", callLogError=$it" } ?: "")
                    Log.i(TAG, msg)
                    DclLogRecorder.log("PHONEBOOK", msg)
                    snapshot
                }

                is WtBluetoothPhoneBookClient.ReadOutcome.Failure -> {
                    if (outcome.error == PhoneBookSyncError.NO_PHONE) {
                        PhoneBookStore.clear(appCtx)
                    }
                    logFailure("read", outcome.error, outcome.detail)
                    _state.value = PhoneBookSyncState.Error(outcome.error, outcome.detail)
                    null
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Unexpected phone book read error", e)
            DclLogRecorder.log("PHONEBOOK", "read exception: ${e.javaClass.simpleName}")
            _state.value = PhoneBookSyncState.Error(PhoneBookSyncError.UNKNOWN, e.message)
            null
        }
    }

    private fun currentConnectedAddress(): String? =
        BluetoothController.snapshot.value.connected.firstOrNull()?.address?.takeIf { it.isNotBlank() }

    private fun isDeviceChanged(cachedAddress: String?, currentAddress: String?): Boolean {
        if (cachedAddress.isNullOrBlank() || currentAddress.isNullOrBlank()) return false
        return !cachedAddress.equals(currentAddress, ignoreCase = true)
    }

    private fun logFailure(stage: String, kind: PhoneBookSyncError, detail: String?) {
        val suffix = detail?.takeIf { it.isNotBlank() }?.let { " detail=$it" } ?: ""
        Log.w(TAG, "Phone book $stage failed kind=$kind$suffix")
        DclLogRecorder.log("PHONEBOOK", "$stage failed kind=$kind$suffix")
    }
}
