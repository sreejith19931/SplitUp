package com.finance.splitup.data

/**
 * The exchange rate of one expense, frozen on the row when the expense was
 * entered.
 *
 * A group balance must not change because the app fetched a new rate: a
 * holiday dinner in CHF keeps the rate of the day it was entered. Rows made
 * before this field existed carry 0 and still convert with the live rate.
 */
object FxRate {

    /** "USD ($)" -> "USD"; Currencies.EUR -> "EUR". */
    fun code(currency: String): String = Currencies.codeOf(currency)

    /** Units of [currency] per one euro, from the live rates. */
    fun liveUnitsPerEur(currency: String): Double {
        if (code(currency) == code(Currencies.EUR)) return 1.0
        val eurPerUnit = Currencies.convertToEUR(1.0, currency)
        return if (eurPerUnit <= 0.0) 1.0 else java.math.BigDecimal.ONE
            .divide(java.math.BigDecimal(eurPerUnit.toString()), 10, java.math.RoundingMode.HALF_UP)
            .toDouble()
    }

    /**
     * Converts with the rate stored on the row.
     *
     * A row with no stored rate (0) is an old row: it converts with the live
     * rate, exactly as before. The target leg still uses the live rate, so a
     * balance shown in another currency is the frozen amount converted today.
     */
    fun convert(
        amount: Double,
        fromCurrency: String,
        toCurrency: String,
        frozenUnitsPerEur: Double
    ): Double {
        if (frozenUnitsPerEur <= 0.0) {
            return Currencies.convert(amount, fromCurrency, toCurrency)
        }
        if (code(fromCurrency) == code(toCurrency)) return amount
        val eur = java.math.BigDecimal(amount.toString())
            .divide(java.math.BigDecimal(frozenUnitsPerEur.toString()), 10, java.math.RoundingMode.HALF_UP)
            .toDouble()
        if (code(toCurrency) == code(Currencies.EUR)) return eur
        return Currencies.convert(eur, Currencies.EUR, toCurrency)
    }

    /** Converts a personal expense with the rate frozen on its row. */
    fun convertExpense(expense: Expense, toCurrency: String): Double =
        convert(expense.amount, expense.currency, toCurrency, expense.fxRateToEur)

    /**
     * The rate to store on a new row, and the date of that rate.
     * A euro row needs neither, so both stay 0.
     */
    fun freeze(currency: String, rateDate: Long): Pair<Double, Long> {
        if (code(currency) == code(Currencies.EUR)) return 0.0 to 0L
        return liveUnitsPerEur(currency) to (if (rateDate > 0L) rateDate else System.currentTimeMillis())
    }

    /**
     * The newest rate date among the rows that needed a conversion into
     * [targetCurrency], or 0 when every row is already in that currency.
     * The screens show this date next to a converted balance.
     */
    fun frozenDateFor(group: Group, targetCurrency: String): Long {
        val target = code(targetCurrency)
        return group.expenses
            .filter { code(it.currency) != target && it.fxRateDate > 0L }
            .maxOfOrNull { it.fxRateDate } ?: 0L
    }

    /** The rate date as the device shows a date: "13. Dez. 2026" on a German phone. */
    fun displayLabel(dateMs: Long): String =
        LocaleFormats.mediumDate(
            java.time.Instant.ofEpochMilli(dateMs)
                .atZone(java.time.ZoneId.systemDefault())
                .toLocalDate()
        )

    /** "12 Dec 2026" for a rate date (reports keep one fixed form). */
    fun label(dateMs: Long): String =
        java.time.Instant.ofEpochMilli(dateMs)
            .atZone(java.time.ZoneId.systemDefault())
            .format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", java.util.Locale.US))
}
