package vad.dashing.tbox.phone

import vad.dashing.tbox.ui.launcher.LauncherPhonePreset
import java.util.Locale

internal data class CallerInfo(
    val displayName: String?,
    val phoneNumber: String,
    val matchedFromPreset: Boolean,
)

internal enum class IncomingCallVoiceAnswer {
    ANSWER,
    DECLINE,
    UNKNOWN,
}

internal object CallerIdResolver {
    private val DECLINE_PHRASES = listOf(
        "не надо", "не нужно", "не хочу", "не стоит", "не бери", "не поднимай",
        "не отвечай", "не принимай", "отклони звонок", "отклонить звонок",
        "сбрось звонок", "сбросить звонок", "отклони", "отклонить", "отклоняй",
        "сбрось", "сбросить", "сбрасывай", "скинь", "скинуть", "отмена", "отменить",
        "положи трубку", "положи", "отбой", "нет", "неа",
        "no", "nope", "decline", "reject", "hang up", "ignore",
        "don't answer", "don t answer", "do not answer", "dont answer",
        "don't pick up", "don t pick up", "do not pick up",
    )

    private val ANSWER_PHRASES = listOf(
        "подними трубку", "поднять трубку", "возьми трубку", "бери трубку",
        "подними", "поднять", "ответь", "ответить", "прими", "принять",
        "возьми", "бери", "давай", "конечно", "слушаю", "алло", "ага", "угу", "да",
        "yes", "yeah", "yep", "answer", "pick up", "accept", "take it", "hello",
    )

    private val NON_WORD_REGEX = Regex("[^\\p{L}\\d]+")

    fun classifyIncomingCallAnswer(transcript: String): IncomingCallVoiceAnswer {
        val normalized = transcript
            .lowercase(Locale.ROOT)
            .replace('ё', 'е')
            .replace(NON_WORD_REGEX, " ")
            .trim()
        if (normalized.isEmpty()) return IncomingCallVoiceAnswer.UNKNOWN
        val padded = " $normalized "
        if (DECLINE_PHRASES.any { padded.contains(" $it ") }) {
            return IncomingCallVoiceAnswer.DECLINE
        }
        if (ANSWER_PHRASES.any { padded.contains(" $it ") }) {
            return IncomingCallVoiceAnswer.ANSWER
        }
        return IncomingCallVoiceAnswer.UNKNOWN
    }

    fun normalizeDigits(raw: String): String {
        val stripped = stripPhoneFormatting(raw)
        val source = if (stripped.isNotBlank()) stripped else raw
        val digits = buildString(source.length) {
            for (ch in source) {
                if (ch in '0'..'9') append(ch)
            }
        }
        if (digits.isNotEmpty()) return digits
        return buildString {
            for (ch in source) {
                if (ch == '#' || ch == '*') append(ch)
            }
        }
    }

    private fun stripPhoneFormatting(raw: String): String =
        raw.trim().replace(Regex("[\\s()\\-+]"), "")

    private fun normalizeRussianPrefix(digits: String): String =
        if (digits.length == 11 && digits.first() == '8') {
            "7" + digits.substring(1)
        } else {
            digits
        }

    fun phoneNumbersMatch(aDigits: String, bDigits: String): Boolean {
        if (aDigits.isEmpty() || bDigits.isEmpty()) return false
        if (aDigits == bDigits) return true
        val normA = normalizeRussianPrefix(aDigits)
        val normB = normalizeRussianPrefix(bDigits)
        if (normA == normB) return true
        if (normA.length < 10 || normB.length < 10) return false
        return normA.takeLast(10) == normB.takeLast(10)
    }

    fun formatDuration(durationMs: Long): String {
        val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    fun formatIncomingCallAnnouncement(callerName: String?, isRussian: Boolean): String {
        val clean = callerName?.trim().orEmpty()
        return if (isRussian) {
            if (clean.isNotEmpty()) {
                "Вам звонит $clean. Поднять трубку?"
            } else {
                "Вам звонит неизвестный номер. Поднять трубку?"
            }
        } else {
            if (clean.isNotEmpty()) {
                "Incoming call from $clean. Answer?"
            } else {
                "Incoming call from an unknown number. Answer?"
            }
        }
    }

    fun resolveCaller(
        rawNumber: String,
        presets: List<LauncherPhonePreset>,
        contacts: List<PhoneBookContact>,
    ): CallerInfo {
        val trimmed = rawNumber.trim()
        if (trimmed.isEmpty()) {
            return CallerInfo(displayName = null, phoneNumber = "", matchedFromPreset = false)
        }
        val targetDigits = normalizeDigits(trimmed)
        if (targetDigits.isEmpty()) {
            return CallerInfo(displayName = null, phoneNumber = trimmed, matchedFromPreset = false)
        }

        for (preset in presets) {
            val presetName = preset.name.trim()
            if (presetName.isNotEmpty() && phoneNumbersMatch(targetDigits, normalizeDigits(preset.number))) {
                return CallerInfo(
                    displayName = presetName,
                    phoneNumber = trimmed,
                    matchedFromPreset = true,
                )
            }
        }

        for (contact in contacts) {
            val contactName = contact.displayName.trim()
            if (contactName.isEmpty()) continue
            for (phone in contact.numbers) {
                val candidate = phone.strippedNumber.ifBlank {
                    phone.rawNumber.ifBlank { phone.dialNumber }
                }
                if (phoneNumbersMatch(targetDigits, normalizeDigits(candidate))) {
                    return CallerInfo(
                        displayName = contactName,
                        phoneNumber = trimmed,
                        matchedFromPreset = false,
                    )
                }
            }
        }

        return CallerInfo(displayName = null, phoneNumber = trimmed, matchedFromPreset = false)
    }
}
