package vad.dashing.tbox.utils

internal class FuelLevelDwellFilter(
    private val dwellMs: Long = 15_000L,
) {
    private var candidate: UInt? = null
    private var candidateSinceMs = 0L

    fun addValue(newValue: UInt, nowElapsedMs: Long): UInt? {
        val current = candidate
        if (current != newValue || nowElapsedMs < candidateSinceMs) {
            candidate = newValue
            candidateSinceMs = nowElapsedMs
            return null
        }
        return newValue.takeIf { nowElapsedMs - candidateSinceMs >= dwellMs }
    }

    fun reset() {
        candidate = null
        candidateSinceMs = 0L
    }
}
