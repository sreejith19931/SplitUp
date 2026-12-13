package com.finance.splitup.data

import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * How the app SHOWS a date and an amount. The device language decides.
 *
 * A German phone shows "13. Dez. 2026" and "1.234,56"; an English phone shows
 * "Dec 13, 2026" and "1,234.56". The database keeps one fixed form for dates
 * (DateUtils stores "MMM dd, yyyy, h:mm a"), so a change of language never
 * makes a stored row unreadable.
 */
object LocaleFormats {

    // The day-month-year order and the month name follow the device language.
    // A German phone says "13. Dez. 2026"; an English one says "Dec 13, 2026".
    // A language with no entry here falls back to the platform medium form.
    private val datePatterns = mapOf(
        "de" to "d. MMM y",
        "en" to "MMM d, y",
        "fr" to "d MMM y",
        "es" to "d MMM y",
        "it" to "d MMM y",
        "nl" to "d MMM y",
        "pt" to "d 'de' MMM 'de' y",
        "hi" to "d MMM y",
        "ta" to "d MMM y",
        "ml" to "d MMM y"
    )

    /** The date in the form the device language uses. */
    fun mediumDate(date: LocalDate, locale: Locale = Locale.getDefault()): String {
        val pattern = datePatterns[locale.language]
            ?: return date.format(
                DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
            )
        return date.format(DateTimeFormatter.ofPattern(pattern, locale))
    }

    /** Grouping and decimal mark follow the device language. */
    fun amount(value: Double, decimalPlaces: Int = 2, locale: Locale = Locale.getDefault()): String {
        val format = NumberFormat.getNumberInstance(locale)
        format.minimumFractionDigits = decimalPlaces
        format.maximumFractionDigits = decimalPlaces
        return format.format(value)
    }
}
