package com.finance.splitup.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.launch
import androidx.core.app.NotificationCompat
import com.finance.splitup.MainActivity
import com.finance.splitup.data.CategoryDetector
import java.util.Locale
import java.util.regex.Pattern

data class DetectedPaymentTransaction(
    val amount: Double,
    val merchantTitle: String,
    val isIncome: Boolean,
    val category: String,
    val currency: String = Currencies.EUR
)

class PaymentNotificationListenerService : NotificationListenerService() {

    companion object {
        const val ACTION_REVIEW_TRANSACTION = "com.finance.splitup.ACTION_REVIEW_TRANSACTION"
        const val EXTRA_REVIEW_DETECTED_TRANSACTION = "EXTRA_REVIEW_DETECTED_TRANSACTION"
        const val EXTRA_DETECTED_AMOUNT = "EXTRA_DETECTED_AMOUNT"
        const val EXTRA_DETECTED_TITLE = "EXTRA_DETECTED_TITLE"
        const val EXTRA_DETECTED_IS_INCOME = "EXTRA_DETECTED_IS_INCOME"
        const val EXTRA_DETECTED_CATEGORY = "EXTRA_DETECTED_CATEGORY"
        const val EXTRA_DETECTED_CURRENCY = "EXTRA_DETECTED_CURRENCY"

        // L5: use the single HIGH-importance payment channel instead of a
        // duplicate-id channel with the same visible name.
        private const val CHANNEL_ID = NotificationHelper.CHANNEL_PAYMENT_DETECTION
        private const val PAYMENT_GROUP = "splitup_payment_detection_group"
        private const val SUMMARY_NOTIFICATION_ID = 2001
        private const val SUMMARY_REQUEST_CODE = 20010

        // How detected payments are handled: REVIEW (default) posts a
        // "Payment Detected" notification and queues the item for the user;
        // AUTO saves it straight to Personal expenses and posts a confirmation.
        const val PREF_PAYMENT_MODE = "payment_detection_mode"
        const val MODE_REVIEW = "REVIEW"
        const val MODE_AUTO = "AUTO"

        fun getDetectionMode(context: Context): String =
            EncryptedPrefs.getPreferences(context, "splitup_prefs")
                .getString(PREF_PAYMENT_MODE, MODE_REVIEW) ?: MODE_REVIEW

        fun setDetectionMode(context: Context, mode: String) {
            EncryptedPrefs.getPreferences(context, "splitup_prefs")
                .edit().putString(PREF_PAYMENT_MODE, mode).apply()
        }

        fun isNotificationListenerEnabled(context: Context): Boolean {
            val packageName = context.packageName
            val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
            return flat != null && flat.contains(packageName)
        }

        fun isPaymentApp(pkg: String): Boolean {
            val knownPaymentPackages = listOf(
                "com.google.android.apps.walletnf",
                "com.google.android.apps.nfc",
                "com.americanexpress.android.acctsvc",
                "com.chase.sig.android",
                "com.citi.citimobile",
                "com.infonow.bofa",
                "net.one97.paytm",
                "com.phonepe.app",
                // German / European banking & wallet apps
                "com.paypal.android.p2pmobile",
                "com.revolut.android",
                "de.number26.android",
                "com.ing.mobile",
                "com.sparkasse",
                "de.dkb.portalapp",
                "de.traderepublic.app",
                "com.klarna"
            )
            return knownPaymentPackages.any { pkg.contains(it, ignoreCase = true) }
        }

        fun extractMerchantName(title: String, text: String): String {
            val fullText = "$title $text".trim()

            /** Normalizes a raw merchant candidate: cuts date/time/amount/IBAN
             *  tails, drops legal suffixes, caps the word count, sanity-checks. */
            fun tidy(candidate: String): String? {
                var c = candidate
                    .replace(Regex("(?i)\\b(?:GmbH|Gmbh|AG|S\\.?A\\.?R\\.?L\\.?|Ltd|LLC|Inc|Co\\.?\\s?KG)\\b.*$"), "")
                    .replace(Regex("(?i)\\b(?:am|on)\\s+\\d{1,2}[.,/]\\d{1,2}(?:[.,/]\\d{2,4})?\\b.*$"), "")
                    .replace(Regex("(?i)\\b(?:um|at)\\s+\\d{1,2}:\\d{2}\\b.*$"), "")
                    .replace(Regex("\\b\\d{1,3}(?:[.,]\\d{3})*(?:[.,]\\d{2})?\\s*(?:eur|euro|usd|gbp|inr|€|\\$|£)\\b.*$"), "")
                    .replace(Regex("(?i)\\b(?:iban|sepa|ref|id|karte|card|wallet|gpay|paytm|app|bank)\\b.*$"), "")
                    .replace(Regex("[,;:!|·•/\\-–\\s]+$"), "")
                    .replace(Regex("^[,;:!|·•/\\-–\\s]+"), "")
                    .trim()
                // Merchants are almost never more than three words.
                val words = c.split(Regex("\\s+"))
                if (words.size > 3) c = words.take(3).joinToString(" ")
                val valid = c.length in 2..35 &&
                    !c.equals("you", ignoreCase = true) &&
                    !Regex("^\\d+$").matches(c)
                return c.takeIf { valid && it.isNotBlank() }
            }

            // 1) Explicit prepositions: paid TO/AT/FOR X, German bei/an/von/ueber
            val prep = Regex("(?i)\\b(?:at|to|from|for|bei|an|von|ueber)\\s+([A-Za-z0-9&'\\s]{2,35}?)(?:\\s+(?:using|via|on|with|ref|id|card|wallet|gpay|paytm|app|bank|karte|iban|sepa)|[.,!]|$)", RegexOption.IGNORE_CASE)
            prep.find(fullText)?.let { tidy(it.groupValues[1])?.let { m -> return m } }

            // 2) Verb-led: "You paid Amazon 45.90", "bezahlt REWE 12,50"
            val verbLed = Regex("(?i)\\b(?:paid|bezahlt|spent|charged)\\s+(?:at|bei|an|to)?\\s*([A-Za-z][A-Za-z0-9&.'\\-]*(?:\\s+[A-Za-z][A-Za-z0-9&.'\\-]*){0,2})")
            verbLed.find(fullText)?.let { tidy(it.groupValues[1])?.let { m -> return m } }

            // 3) Merchant named AFTER the amount, typical German bank pushes:
            //    "Kartenzahlung 12,50 EUR REWE Markt GmbH", "PayPal: 12,50 EUR an Amazon"
            val afterAmount = Regex("(?i)(?:[€$£]?\\s*\\d[\\d.,]*\\s*(?:eur|usd|gbp|inr)?)[,;:]?\\s+(?:an|bei|at|to)?\\s*(?:(?!eur\\b|usd\\b|gbp\\b|inr\\b|euro\\b)([A-Za-z][A-Za-z0-9&.'\\-]*(?:\\s+(?![Ee]ur\\b)[A-Za-z][A-Za-z0-9&.'\\-]*){0,2}))")
            afterAmount.find(fullText)?.let { tidy(it.groupValues[1])?.let { m -> return m } }

            // Fallback: If title is not a payment app name, use title, otherwise text
            val isGenericTitle = listOf("google wallet", "gpay", "paytm", "phonepe", "amex", "bank", "card", "wallet", "notification", "alert", "banking", "sparkasse", "paypal", "revolut", "n26", "dkb", "klarna", "trade republic").any {
                title.lowercase(Locale.ROOT).contains(it)
            }

            val raw = if (!isGenericTitle && title.isNotBlank() && title.length < 35) title else text
            val cleaned = raw
                .replace(Regex("(?i)payment (?:to|at|from)|spent at|debited for|paid to|paid|charged at|received from|abbuchung(?: an| ueber| über)?|kartenzahlung(?: bei| ueber| über)?|lastschrift(?: an)?|ueberweisung(?: an)?|überweisung(?: an)?|danke fuer ihren einkauf bei|danke für ihren einkauf bei"), "")
                .trim()

            // Blank when nothing usable was found: the notification shows a
            // translated fallback, which a companion object cannot read.
            return tidy(cleaned).orEmpty()
        }

        fun parseCurrencyFromSymbolOrCode(raw: String, defaultCurrency: String = Currencies.EUR): String {
            val upper = raw.uppercase(Locale.ROOT)
            return when {
                // CNY first: it shares ¥ with JPY and must never become JPY.
                upper.contains("CNY") -> Currencies.CNY
                upper.contains("€") || upper.contains("EUR") -> Currencies.EUR
                upper.contains("CA$") || upper.contains("CAD") -> Currencies.CAD
                upper.contains("A$") || upper.contains("AUD") -> Currencies.AUD
                upper.contains("S$") || upper.contains("SGD") -> Currencies.SGD
                upper.contains("£") || upper.contains("GBP") -> Currencies.GBP
                upper.contains("₹") || upper.contains("INR") -> Currencies.INR
                upper.contains("¥") || upper.contains("JPY") -> Currencies.JPY
                upper.contains("CHF") -> Currencies.CHF
                upper.contains("AED") -> Currencies.AED
                upper.contains("$") || upper.contains("USD") -> Currencies.USD
                else -> defaultCurrency
            }
        }

        /** Parses a raw numeric string honoring both EN (1,234.56) and DE
         *  (1.234,56) conventions: with both separators the last one is the
         *  decimal; with a single separator, a group of 1-2 digits after it is
         *  the decimal part, anything longer is a thousands separator. */
        fun parseMonetaryAmount(rawNumber: String): Double? {
            val cleaned = rawNumber.trim()
            if (cleaned.isBlank()) return null
            val hasComma = cleaned.contains(',')
            val hasDot = cleaned.contains('.')
            val normalized = when {
                hasComma && hasDot ->
                    if (cleaned.lastIndexOf(',') > cleaned.lastIndexOf('.'))
                        cleaned.replace(".", "").replace(',', '.')
                    else cleaned.replace(",", "")
                hasComma -> {
                    val parts = cleaned.split(',')
                    if (parts.size == 2 && parts[1].length <= 2) cleaned.replace(',', '.')
                    else cleaned.replace(",", "")
                }
                hasDot -> {
                    val parts = cleaned.split('.')
                    if (parts.size == 2 && parts[1].length <= 2) cleaned
                    else cleaned.replace(".", "")
                }
                else -> cleaned
            }
            return normalized.toDoubleOrNull()
        }

        private const val CURRENCY_CLASS = "([€$£₹]|INR|USD|EUR|GBP|CAD|AUD|JPY|CHF|SGD|AED|CNY)"

        /** Finds the first monetary amount, currency symbol before or after the
         *  number. Returns (amount, currencyCode) or null.
         *  The digit group also accepts single-digit amounts ("$5", "€9") —
         *  the old pattern required at least two digits and silently dropped
         *  small cash-style amounts. */
        fun findFirstAmount(content: String, defaultCurrency: String = Currencies.EUR): Pair<Double, String>? {
            val symbolFirst = Pattern.compile(
                "(?i)$CURRENCY_CLASS\\s*([0-9](?:[0-9.,]{0,15}[0-9])?)", Pattern.CASE_INSENSITIVE)
            val numberFirst = Pattern.compile(
                "(?i)([0-9](?:[0-9.,]{0,15}[0-9])?)\\s*$CURRENCY_CLASS", Pattern.CASE_INSENSITIVE)

            val symMatcher = symbolFirst.matcher(content)
            if (symMatcher.find()) {
                val amount = parseMonetaryAmount(symMatcher.group(2) ?: "")
                if (amount != null && amount > 0.0) {
                    return amount to parseCurrencyFromSymbolOrCode(symMatcher.group(1) ?: "", defaultCurrency)
                }
            }
            val numMatcher = numberFirst.matcher(content)
            if (numMatcher.find()) {
                val amount = parseMonetaryAmount(numMatcher.group(1) ?: "")
                if (amount != null && amount > 0.0) {
                    return amount to parseCurrencyFromSymbolOrCode(numMatcher.group(2) ?: "", defaultCurrency)
                }
            }
            return null
        }

        // Notifications that mention these are informational (balance, OTP,
        // shipping updates, promos) — never a spendable/income event.
        private val falsePositiveKeywords = listOf(
            "otp", "verification", "one-time", "balance", "statement",
            "available", "order", "shipped", "delivery", "coupon", "promo",
            "you won", "jackpot", "lottery", "login", "signed in", "new sign-in",
            "added to cart", "wishlist", "invoice available", "draft",
            // German balance/statement phrasing ("Guthaben erhalten" = income stays allowed)
            "kontostand", "guthaben beträgt", "neues guthaben", "beträgt", "kontoauszug"
        )

        fun parseNotification(
            title: String,
            text: String,
            bigText: String = "",
            packageName: String,
            ownPackageName: String = "com.finance.splitup",
            defaultCurrency: String = Currencies.EUR
        ): DetectedPaymentTransaction? {
            if (packageName == ownPackageName) return null
            val fullContent = "$title $text $bigText".trim()
            if (fullContent.isBlank()) return null

            val (detectedAmount, detectedCurrency) = findFirstAmount(fullContent, defaultCurrency)
                ?: return null

            val lowerContent = fullContent.lowercase(Locale.ROOT)
            if (falsePositiveKeywords.any { lowerContent.contains(it) }) return null

            val expenseKeywords = listOf(
                "spent", "paid", "debited", "charged", "purchase", "withdrawn", "payment of", "sent",
                "abgebucht", "gezahlt", "bezahlt", "kartenzahlung", "lastschrift", "abbuchung", "zahlung über", "verbindlich"
            )
            val incomeKeywords = listOf(
                "received", "credited", "refund", "deposit", "erhalten", "gutgeschrieben", "erstattet", "guthaben", "eingegangen"
            )

            val isExpense = expenseKeywords.any { lowerContent.contains(it) }
            val isIncome = incomeKeywords.any { lowerContent.contains(it) }

            if (isExpense || isIncome || isPaymentApp(packageName)) {
                val transactionIsIncome = isIncome && !isExpense
                val merchantName = extractMerchantName(title, text)
                val category = CategoryDetector.detectCategoryFromTitle(merchantName)

                return DetectedPaymentTransaction(
                    amount = detectedAmount,
                    merchantTitle = merchantName,
                    isIncome = transactionIsIncome,
                    category = category,
                    currency = detectedCurrency
                )
            }
            return null
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val packageName = sbn.packageName ?: return
        val notification = sbn.notification ?: return

        // Skip ongoing (progress/charging bars) and grouped-summary shells:
        // their text is noise, not a payment event.
        if (notification.flags and android.app.Notification.FLAG_ONGOING_EVENT != 0) return
        if (notification.flags and android.app.Notification.FLAG_GROUP_SUMMARY != 0) return
        if (sbn.isOngoing) return

        val extras = notification.extras ?: return
        val title = extras.getCharSequence("android.title")?.toString() ?: ""
        val text = extras.getCharSequence("android.text")?.toString() ?: ""
        val bigText = extras.getCharSequence("android.bigText")?.toString() ?: ""

        val prefs = EncryptedPrefs.getPreferences(applicationContext, "splitup_prefs")
        val userDefaultCurrency = prefs.getString("default_currency", Currencies.EUR) ?: Currencies.EUR

        val detected = parseNotification(
            title = title,
            text = text,
            bigText = bigText,
            packageName = packageName,
            ownPackageName = applicationContext.packageName,
            defaultCurrency = userDefaultCurrency
        )

        if (detected != null) {
            // Debounce: notification apps often repost the same event within
            // seconds (update, group re-post). Suppress identical detections
            // within a 90-second window so the user never sees duplicates.
            val dedupKey = "${packageName}|${detected.amount}|${detected.isIncome}|${detected.merchantTitle}"
            val now = System.currentTimeMillis()
            val lastSeen = prefs.getLong("pd_last_seen_$dedupKey", 0L)
            if (now - lastSeen < 90_000L) return
            prefs.edit().putLong("pd_last_seen_$dedupKey", now).apply()

            if (getDetectionMode(applicationContext) == MODE_AUTO) {
                autoSaveTransaction(applicationContext, detected)
                return
            }

            // Persist BEFORE posting the notification: the collapsed group
            // summary tap and even a failed notification tap must never lose
            // the detection — the review screen reads this inbox.
            PendingPaymentStore.add(
                applicationContext,
                PendingPayment(
                    id = java.util.UUID.randomUUID().toString(),
                    title = detected.merchantTitle,
                    amount = detected.amount,
                    isIncome = detected.isIncome,
                    category = detected.category,
                    currency = detected.currency,
                    detectedAt = now
                )
            )

            postReviewNotification(
                context = applicationContext,
                amount = detected.amount,
                merchantTitle = detected.merchantTitle,
                isIncome = detected.isIncome,
                category = detected.category,
                currency = detected.currency
            )
        }
    }

    private fun postReviewNotification(
        context: Context,
        amount: Double,
        merchantTitle: String,
        isIncome: Boolean,
        category: String,
        currency: String = Currencies.EUR
    ) {
        // One creator for every channel, with the name from a string resource.
        NotificationHelper.createAllNotificationChannels(context)
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        // Route to the review inbox: reliable even for the collapsed group
        // summary (which carries no per-item extras) and lists ALL detections.
        val targetIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("extra_target_screen", "payment_review")
        }

        // L4: stable request code keyed on the route, not the clock, so two
        // rapid detections never overwrite each other's PendingIntent extras.
        val pendingIntent = PendingIntent.getActivity(
            context,
            "payment_review".hashCode(),
            targetIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val typeText = context.getString(
            if (isIncome) com.finance.splitup.R.string.service_type_income
            else com.finance.splitup.R.string.service_type_expense
        )
        val symbol = Currencies.getSymbol(currency)
        val formattedPrice = "$symbol${com.finance.splitup.data.LocaleFormats.fixed2(amount)}"
        val shownMerchant = merchantTitle.ifBlank {
            context.getString(com.finance.splitup.R.string.service_detected_transaction)
        }

        // Group all detections so MIUI/Android collapse them into one entry;
        // the summary below is the tappable one for the collapsed group.
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(com.finance.splitup.R.drawable.ic_stat_notify)
            .setContentTitle(context.getString(com.finance.splitup.R.string.service_detected_title, shownMerchant))
            .setContentText(context.getString(com.finance.splitup.R.string.service_detected_body, typeText, formattedPrice))
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    context.getString(com.finance.splitup.R.string.service_detected_big, typeText, formattedPrice, shownMerchant)
                )
            )
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setGroup(PAYMENT_GROUP)

        // Stable ID per transaction content: distinct amounts get distinct
        // notifications; an identical re-post replaces itself instead of piling up.
        val notificationId = ("pd_review_${merchantTitle}_${amount}_$isIncome").hashCode()
        notificationManager.notify(notificationId, builder.build())

        // A tappable group summary: tapping the collapsed group in the
        // notification panel opens the review screen with all detections.
        postGroupSummary(
            context,
            context.getString(com.finance.splitup.R.string.service_detected_summary, typeText, formattedPrice, shownMerchant),
            notificationManager
        )
    }

    /** AUTO mode: write the detected payment straight into Personal expenses
     *  (same shape as the recurring-expense auto-log) and confirm via a
     *  notification that deep-links to the Personal tab. */
    private fun autoSaveTransaction(context: Context, detected: DetectedPaymentTransaction) {
        // onNotificationPosted is not a suspend function; fire the DB write on IO.
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO + kotlinx.coroutines.SupervisorJob()).launch {
            try {
                val database = com.finance.splitup.data.db.AppDatabase.getDatabase(context)
                // "Today" always reads; the fallback keeps the compile honest
                // without inventing a second date rule.
                val dateStr = com.finance.splitup.data.DateUtils.normalizeExpenseDate("Today") ?: "Today"
                if (detected.isIncome) {
                    val income = com.finance.splitup.data.db.IncomeEntity(
                        id = java.util.UUID.randomUUID().toString(),
                        title = detected.merchantTitle,
                        amount = detected.amount,
                        source = detected.merchantTitle,
                        date = dateStr,
                        currency = detected.currency,
                        isDirty = true
                    )
                    database.financeDao().insertIncome(income)
                    // No duplicate INCOME-category expense row: invisible in every
                    // list yet counted by totalIncome, and deleting the income from
                    // the Income tab left the phantom expense behind forever.
                } else {
                    val frozenRate = FxRate.freeze(detected.currency, 0L)
                    database.financeDao().insertExpense(
                        com.finance.splitup.data.db.ExpenseEntity(
                            id = java.util.UUID.randomUUID().toString(),
                            title = detected.merchantTitle,
                            amount = detected.amount,
                            category = detected.category,
                            date = dateStr,
                            description = context.getString(com.finance.splitup.R.string.service_auto_log_description),
                            paidBy = "You",
                            currency = detected.currency,
                            // Freeze the day's rate like a typed expense.
                            fxRateToEur = frozenRate.first,
                            fxRateDate = frozenRate.second,
                            // A stored value, not prose: it is compared as it is.
                            paymentMethod = "Auto Debit",
                            isDirty = true
                        )
                    )
                }
                postAutoSavedNotification(
                    context = context,
                    amount = detected.amount,
                    merchantTitle = detected.merchantTitle,
                    isIncome = detected.isIncome,
                    currency = detected.currency
                )
            } catch (e: Exception) {
                com.finance.splitup.data.AppLog.e("PaymentDetection", "Auto-save failed", e)
                // Never lose the payment silently: fall back to the review inbox.
                PendingPaymentStore.add(
                    context,
                    PendingPayment(
                        id = java.util.UUID.randomUUID().toString(),
                        title = detected.merchantTitle,
                        amount = detected.amount,
                        isIncome = detected.isIncome,
                        category = detected.category,
                        currency = detected.currency,
                        detectedAt = System.currentTimeMillis()
                    )
                )
                postReviewNotification(
                    context = context,
                    amount = detected.amount,
                    merchantTitle = detected.merchantTitle,
                    isIncome = detected.isIncome,
                    category = detected.category,
                    currency = detected.currency
                )
            }
        }
    }

    private fun postAutoSavedNotification(
        context: Context,
        amount: Double,
        merchantTitle: String,
        isIncome: Boolean,
        currency: String
    ) {
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val typeText = context.getString(
            if (isIncome) com.finance.splitup.R.string.service_type_income
            else com.finance.splitup.R.string.service_type_expense
        )
        val formattedPrice = "${Currencies.getSymbol(currency)}${com.finance.splitup.data.LocaleFormats.fixed2(amount)}"

        val targetIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("extra_target_screen", "personal_expenses")
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            ("pd_auto_$merchantTitle$amount").hashCode(),
            targetIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(com.finance.splitup.R.drawable.ic_stat_notify)
            .setContentTitle(context.getString(com.finance.splitup.R.string.service_auto_saved_title, typeText))
            .setContentText(
                if (isIncome) context.getString(com.finance.splitup.R.string.service_auto_saved_body_income, typeText, formattedPrice, merchantTitle)
                else context.getString(com.finance.splitup.R.string.service_auto_saved_body_expense, typeText, formattedPrice, merchantTitle)
            )
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    if (isIncome) context.getString(
                        com.finance.splitup.R.string.service_auto_saved_big_income, typeText, formattedPrice, merchantTitle
                    ) else context.getString(
                        com.finance.splitup.R.string.service_auto_saved_big_expense, typeText, formattedPrice, merchantTitle
                    )
                )
            )
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
        notificationManager.notify(("pd_auto_$merchantTitle$amount$isIncome").hashCode(), builder.build())
    }

    private fun postGroupSummary(context: Context, summaryText: String, notificationManager: NotificationManager) {
        val targetIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("extra_target_screen", "payment_review")
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            SUMMARY_REQUEST_CODE,
            targetIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val summary = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(com.finance.splitup.R.drawable.ic_stat_notify)
            .setContentTitle(context.getString(com.finance.splitup.R.string.service_group_summary_title))
            .setContentText(summaryText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(summaryText))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setGroup(PAYMENT_GROUP)
            .setGroupSummary(true)
            .build()
        notificationManager.notify(SUMMARY_NOTIFICATION_ID, summary)
    }
}
