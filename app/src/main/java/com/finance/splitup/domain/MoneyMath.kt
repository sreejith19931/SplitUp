package com.finance.splitup.domain


/**
 * Central money-rounding helpers.
 *
 * The app models money as Double (documented architectural debt — see notes on
 * migrating to minor units). Until that migration happens, every monetary
 * rounding MUST go through here so the whole codebase applies one identical
 * half-up 2-decimal rule instead of scattered round(x*100)/100.0 copies.
 */
object MoneyMath {

    /**
     * Rounds a monetary value to 2 decimals using the app-wide convention
     * (decimal half-up). Implemented via BigDecimal on the shortest decimal
     * representation so that values like 12.345 (which are 12.3449... in
     * binary) round to 12.35 as a human expects, instead of the
     * multiply-by-100 drift artifacts of naive double rounding.
     */
    fun round2(value: Double): Double {
        val bd = java.math.BigDecimal(value.toString())
        return bd.setScale(2, java.math.RoundingMode.HALF_UP).toDouble()
    }

    /** True when the value rounds to effectively zero at the cent level. */
    fun isZero(value: Double): Boolean = kotlin.math.abs(value) < 0.01

    // ------------------------------------------------------------------
    // Minor-units foundation (step 1 of the Double -> cents migration)
    // ------------------------------------------------------------------
    //
    // These helpers establish the single conversion boundary between the
    // Double-based domain and integer minor units (cents). New code that
    // accumulates, compares or persists money should convert via
    // [toMinorUnits], operate on Longs, and convert back with
    // [fromMinorUnits]. Migrating existing call sites is then a mechanical
    // sweep that can be done screen-by-screen without touching this API.
    //
    // Conversion uses half-up rounding at the cent boundary, matching
    // [round2], so double<->minor round-trips are stable:
    // fromMinorUnits(toMinorUnits(x)) == round2(x) for all realistic inputs.

    /** Converts a major-unit Double to integer minor units (cents), half-up. */
    fun toMinorUnits(major: Double): Long =
        java.math.BigDecimal(major.toString())
            .movePointRight(2)
            .setScale(0, java.math.RoundingMode.HALF_UP)
            .longValueExact()

    /** Converts integer minor units (cents) back to a major-unit Double. */
    fun fromMinorUnits(minor: Long): Double = minor / 100.0

    /**
     * Distributes [amount] across [parts] shares in minor units so the parts
     * always sum to exactly the total — the classic "penny-splitting" rule.
     * Remainder cents are assigned one per share, in order. Returns values
     * in MINOR units; convert with [fromMinorUnits] for display.
     */
    fun splitEvenlyInMinorUnits(amountMinor: Long, parts: Int): List<Long> {
        require(parts > 0) { "parts must be positive" }
        if (parts == 1) return listOf(amountMinor)
        val base = amountMinor / parts
        var remainder = amountMinor - base * parts
        return List(parts) { idx ->
            if (remainder > 0) {
                remainder--
                base + 1
            } else if (remainder < 0) {
                remainder++
                base - 1
            } else {
                base
            }
        }
    }

    /** Adds money values with BigDecimal and rounds once at the end. */
    fun sumRounded(values: Iterable<Double>): Double =
        values.fold(java.math.BigDecimal.ZERO) { acc, value ->
            acc + java.math.BigDecimal(value.toString())
        }.setScale(2, java.math.RoundingMode.HALF_UP).toDouble()

    /**
     * Splits [totalMinor] by raw share values (proportional), putting the
     * rounding remainder on the last share so the parts always sum exactly to
     * the total. Uses BigDecimal for the ratio, never floating-point.
     */
    fun splitBySharesInMinorUnits(totalMinor: Long, weights: List<Double>): List<Long> {
        require(weights.isNotEmpty()) { "weights must not be empty" }
        val absWeights = weights.map { java.math.BigDecimal(it.toString()).abs() }
        val totalWeight = absWeights.fold(java.math.BigDecimal.ZERO) { acc, w -> acc + w }
        val totalBd = java.math.BigDecimal.valueOf(totalMinor)
        var accumulated = 0L
        return weights.indices.map { index ->
            val share = if (index == weights.lastIndex) {
                totalMinor - accumulated
            } else if (totalWeight.signum() > 0) {
                totalBd.multiply(absWeights[index])
                    .divide(totalWeight, 0, java.math.RoundingMode.HALF_UP)
                    .toLong()
            } else {
                totalMinor / weights.size
            }
            accumulated += share
            share
        }
    }

    /**
     * Converts every balance to minor units, removes any cent residual from the
     * largest balance so the balances sum to exactly zero, and converts back.
     * Any residual size is corrected (not only a few cents).
     */
    fun adjustResidualToZero(balances: Map<String, Double>): Map<String, Double> {
        if (balances.isEmpty()) return emptyMap()
        val minor = balances.mapValues { toMinorUnits(it.value) }.toMutableMap()
        val residual = minor.values.sum()
        if (residual != 0L) {
            val key = minor.maxByOrNull { kotlin.math.abs(it.value) }?.key
            if (key != null) minor[key] = minor.getValue(key) - residual
        }
        return minor.mapValues { fromMinorUnits(it.value) }
    }
}
