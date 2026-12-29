package vad.dashing.tbox.mbcan

import java.util.Locale

internal object VehicleGearDomain {
    fun decodePrndBitmask(raw: Int): String? = when (raw) {
        1 -> "N"
        2 -> "R"
        4 -> "P"
        8 -> "D"
        else -> null
    }

    /**
     * A9 mbCAN reverse gear switch polarity: 0 or 2 -> engaged (true), 1 -> disengaged (false).
     */
    fun decodeReverseGearSwitch(raw: Int): Boolean? = when (raw) {
        0, 2 -> true
        1 -> false
        else -> null
    }

    /**
     * A10 VHAL 289412135 (R_0400_CEM_2_ReverseGearSwitch) polarity: 1 or 2 -> engaged (true), 0 -> disengaged (false).
     */
    fun decodeVhalReverseGearSwitch(raw: Int): Boolean? = when (raw) {
        1, 2 -> true
        0 -> false
        else -> null
    }

    fun normalizePrnd(raw: String?): String? {
        val trimmed = raw?.trim()?.uppercase(Locale.ROOT)?.takeIf { it.isNotEmpty() } ?: return null
        return when {
            trimmed == "P" || trimmed == "PARK" -> "P"
            trimmed == "R" || trimmed == "REVERSE" -> "R"
            trimmed == "N" || trimmed == "NEUTRAL" -> "N"
            trimmed == "D" || trimmed == "DRIVE" -> "D"
            else -> null
        }
    }

    /**
     * Priority scheme for manual gearbox reverse detection:
     * 1. HU PRND == "R" -> true
     * 2. HU PRND known and != "R" -> false
     * 3. HU PRND absent and reverseGearSwitch == true -> true
     * 4. Otherwise -> tboxGearBoxMode normalized/checked for "R"
     */
    fun isReverseEngaged(
        reverseGearSwitch: Boolean?,
        huGearBoxMode: String?,
        tboxGearBoxMode: String?,
    ): Boolean {
        val huNormalized = normalizePrnd(huGearBoxMode)
        if (huNormalized != null) {
            return huNormalized == "R"
        }
        if (reverseGearSwitch == true) {
            return true
        }
        val tboxNormalized = normalizePrnd(tboxGearBoxMode)
        if (tboxNormalized != null) {
            return tboxNormalized == "R"
        }
        return tboxGearBoxMode?.uppercase(Locale.ROOT)?.contains('R') == true
    }
}
