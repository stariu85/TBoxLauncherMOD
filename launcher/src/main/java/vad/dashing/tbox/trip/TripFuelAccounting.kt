package vad.dashing.tbox.trip

object TripFuelAccounting {
    const val CONSUME_MIN_DELTA_PERCENT = 0.3f
    const val REFUEL_RISE_PERCENT = 4f

    data class FuelCalibratedStepResult(
        val consumedLiters: Float,
        val baselineCalibratedLiters: Float,
        val baselinePercent: Float,
        val refuelDetected: Boolean,
        val refueledLitersThisStep: Float,
    )

    fun applyFuelCalibratedLitersStep(
        currentConsumedLiters: Float,
        lastCalibratedLiters: Float?,
        litersNow: Float,
        baselinePercentNow: Float,
        tankLiters: Float,
        detectRefuels: Boolean = true,
    ): FuelCalibratedStepResult {
        val refuelRiseLiters = tankLiters * (REFUEL_RISE_PERCENT / 100f)
        val consumeMinLiters = tankLiters * (CONSUME_MIN_DELTA_PERCENT / 100f)
        if (lastCalibratedLiters == null) {
            return FuelCalibratedStepResult(
                consumedLiters = currentConsumedLiters,
                baselineCalibratedLiters = litersNow,
                baselinePercent = baselinePercentNow,
                refuelDetected = false,
                refueledLitersThisStep = 0f,
            )
        }
        val delta = litersNow - lastCalibratedLiters
        val refuel = detectRefuels && delta >= refuelRiseLiters
        val consumed = when {
            refuel -> currentConsumedLiters
            delta <= -consumeMinLiters -> currentConsumedLiters + (-delta)
            else -> currentConsumedLiters
        }
        val refueledStep = if (refuel) delta else 0f
        return FuelCalibratedStepResult(
            consumedLiters = consumed,
            baselineCalibratedLiters = litersNow,
            baselinePercent = baselinePercentNow,
            refuelDetected = refuel,
            refueledLitersThisStep = refueledStep,
        )
    }
}
