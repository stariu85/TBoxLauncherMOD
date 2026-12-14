package vad.dashing.tbox.utils

import android.os.SystemClock

class MotorHoursBuffer(private val maxDif: Float = 0.02f) {
    private var lastTime = SystemClock.elapsedRealtime()
    private var lastRPM = 0f

    fun updateValue(rpm: Float): Float {
        if (rpm < 100f && lastRPM < 100f) {
            lastRPM = rpm
            lastTime = SystemClock.elapsedRealtime()
            return 0f
        }
        lastRPM = rpm
        val newHours = (SystemClock.elapsedRealtime() - lastTime) / 3600000.0f
        if (newHours > 10 * maxDif) {
            lastTime = SystemClock.elapsedRealtime()
            return 0f
        } else if (newHours >= maxDif) {
            lastTime = SystemClock.elapsedRealtime()
            return newHours
        } else {
            return 0f
        }
    }
}