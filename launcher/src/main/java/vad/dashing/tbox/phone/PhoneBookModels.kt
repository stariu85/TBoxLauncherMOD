package vad.dashing.tbox.phone

/**
 * Raw row returned by `com.openos.bluetoothexp.entity.Contact` via `wt.bluetooth`.
 */
internal data class RawBtContactRow(
    val contactName: String,
    val phoneNumber: String,
    val stripSeparatorsNumber: String,
    val nameLetter: String = "",
    val firstLetter: String = "",
)

/**
 * Raw row returned by `com.openos.bluetoothexp.entity.CallLog` via `wt.bluetooth`.
 */
internal data class RawBtCallLogRow(
    val callLogName: String,
    val phoneNumber: String,
    val callLogType: Int,
    val phoneTime: String,
    val stripSeparatorsNumber: String = "",
    val phoneTimeMillis: Long? = null,
)

/**
 * Normalized phone number entry inside a grouped [PhoneBookContact] card.
 */
internal data class PhoneBookNumber(
    val rawNumber: String,
    val dialNumber: String,
    val strippedNumber: String,
)

/**
 * Grouped Bluetooth phone book contact: one card may hold multiple numbers.
 * When the source row has a blank name, [name] is empty and [displayName] falls back to the number.
 */
internal data class PhoneBookContact(
    val id: String,
    val name: String,
    val displayName: String,
    val sortLetter: String,
    val nameLetter: String,
    val numbers: List<PhoneBookNumber>,
)

internal enum class PhoneCallLogType(val rawCode: Int) {
    UNKNOWN(0),
    INCOMING(1),
    OUTGOING(2),
    MISSED(3);

    companion object {
        fun fromRaw(code: Int): PhoneCallLogType = when (code) {
            1 -> INCOMING
            2 -> OUTGOING
            3 -> MISSED
            else -> UNKNOWN
        }
    }
}

internal data class PhoneBookCallLogEntry(
    val id: String,
    val name: String,
    val displayName: String,
    val phoneNumber: String,
    val dialNumber: String,
    val type: PhoneCallLogType,
    val rawType: Int,
    val rawTime: String,
    val timeMillis: Long?,
)

internal data class PhoneBookSnapshot(
    val contacts: List<PhoneBookContact>,
    val callLogs: List<PhoneBookCallLogEntry>,
    val syncedAtMs: Long,
    val rawContactRows: Int,
    val deviceAddress: String? = null,
    val deviceName: String? = null,
    val callLogError: String? = null,
)

internal enum class PhoneBookSyncError {
    NO_PHONE,
    NOT_DOWNLOADED,
    SERVICE_UNAVAILABLE,
    SYNC_REJECTED,
    SYNC_TIMEOUT,
    UNKNOWN,
}

internal sealed interface PhoneBookSyncState {
    data object Idle : PhoneBookSyncState
    data object Reading : PhoneBookSyncState
    data object Reloading : PhoneBookSyncState
    data class Error(
        val kind: PhoneBookSyncError,
        val detail: String? = null,
    ) : PhoneBookSyncState
}
