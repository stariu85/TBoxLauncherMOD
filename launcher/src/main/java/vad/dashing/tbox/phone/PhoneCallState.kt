package vad.dashing.tbox.phone

enum class PhoneCallState {
    UNKNOWN,
    IDLE,
    INCOMING,
    ACTIVE,
    DIALING,
    HELD,
}

enum class PhoneCallDirection {
    NONE,
    OUTGOING,
    INCOMING,
}

data class PhoneCallSnapshot(
    val hfpConnected: Boolean = false,
    val callState: PhoneCallState = PhoneCallState.UNKNOWN,
    val direction: PhoneCallDirection = PhoneCallDirection.NONE,
    val number: String = "",
    val answerSupported: Boolean = false,
    val hangupSupported: Boolean = false,
    val observerActive: Boolean = false,
    val micMuted: Boolean = false,
    val audioInHost: Boolean = true,
    val callStartedAtElapsedMs: Long = 0L,
)

sealed class PhoneCallControlResult {
    data object Success : PhoneCallControlResult()
    data class Failure(val message: String) : PhoneCallControlResult()
}

internal fun nextObservedCallNumber(
    previousState: PhoneCallState,
    previousNumber: String,
    nextState: PhoneCallState,
    parsedNumber: String,
): String {
    if (parsedNumber.isNotBlank()) return parsedNumber
    return if (nextState == PhoneCallState.IDLE || nextState == previousState) {
        previousNumber
    } else {
        ""
    }
}
