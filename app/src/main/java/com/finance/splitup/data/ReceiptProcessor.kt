package com.finance.splitup.data

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

object ReceiptProcessor {
    // A single recognizer client is reused across scans: constructing an ML Kit
    // detector costs ~100ms of warm-up per call and the client is thread-safe.
    private val recognizer by lazy {
        com.google.mlkit.vision.text.TextRecognition.getClient(
            com.google.mlkit.vision.text.latin.TextRecognizerOptions.DEFAULT_OPTIONS
        )
    }

    suspend fun processReceiptImage(bitmap: Bitmap?): ExtractedReceipt = suspendCancellableCoroutine { continuation ->
        val emptyResult = ExtractedReceipt(
            merchantName = "Unrecognized Receipt",
            date = "Today",
            totalAmount = 0.0,
            subtotal = 0.0,
            taxAmount = 0.0,
            tipAmount = 0.0,
            lineItems = emptyList(),
            currency = Currencies.EUR,
            confidenceScore = 0.0f
        )

        if (bitmap == null) {
            continuation.resume(emptyResult)
            return@suspendCancellableCoroutine
        }

        try {
            val maxDimension = 1600
            val scaledBitmap = if (bitmap.width > maxDimension || bitmap.height > maxDimension) {
                val ratio = minOf(maxDimension.toFloat() / bitmap.width, maxDimension.toFloat() / bitmap.height)
                Bitmap.createScaledBitmap(bitmap, (bitmap.width * ratio).toInt(), (bitmap.height * ratio).toInt(), true)
            } else {
                bitmap
            }
            val image = InputImage.fromBitmap(scaledBitmap, 0)
            recognizer.process(image)
                .addOnSuccessListener { result ->
                    if (!continuation.isActive) return@addOnSuccessListener
                    val rawText = result.text
                    if (rawText.isBlank()) {
                        continuation.resume(emptyResult)
                        return@addOnSuccessListener
                    }
                    val reconstructedText = reconstructTextByLines(result)
                    val textToParse = if (reconstructedText.isNotBlank()) reconstructedText else rawText
                    val extracted = parseReceiptText(textToParse, aggregateOcrConfidence(result))
                    continuation.resume(extracted)
                }
                .addOnFailureListener {
                    if (continuation.isActive) {
                        continuation.resume(emptyResult)
                    }
                }
        } catch (_: Exception) {
            if (continuation.isActive) {
                continuation.resume(emptyResult)
            }
        }
    }

    /**
     * Aggregates ML Kit's per-line recognition confidence into a single 0..1
     * score, weighted by line length so long merchant/item lines count more
     * than stray punctuation. Returns null when the model does not report
     * confidence (caller then falls back to the parse-quality heuristic).
     */
    private fun aggregateOcrConfidence(visionText: com.google.mlkit.vision.text.Text): Float? {
        var weightedSum = 0.0f
        var totalWeight = 0.0f
        for (block in visionText.textBlocks) {
            for (line in block.lines) {
                val conf = line.confidence
                val weight = line.text.trim().length.toFloat()
                if (conf != null && conf > 0f && weight > 0f) {
                    weightedSum += conf * weight
                    totalWeight += weight
                }
            }
        }
        return if (totalWeight > 0f) (weightedSum / totalWeight).coerceIn(0f, 1f) else null
    }

    suspend fun detectReceiptBoundsInBitmap(bitmap: Bitmap?): android.graphics.RectF? = suspendCancellableCoroutine { continuation ->
        if (bitmap == null) {
            continuation.resume(null)
            return@suspendCancellableCoroutine
        }
        val inputImage = InputImage.fromBitmap(bitmap, 0)
        recognizer.process(inputImage)
            .addOnSuccessListener { visionText ->
                if (visionText.textBlocks.isEmpty()) {
                    continuation.resume(null)
                } else {
                    var minX = Float.MAX_VALUE
                    var minY = Float.MAX_VALUE
                    var maxX = Float.MIN_VALUE
                    var maxY = Float.MIN_VALUE

                    val w = bitmap.width.toFloat()
                    val h = bitmap.height.toFloat()

                    for (block in visionText.textBlocks) {
                        block.boundingBox?.let { rect ->
                            if (rect.left < minX) minX = rect.left.toFloat()
                            if (rect.top < minY) minY = rect.top.toFloat()
                            if (rect.right > maxX) maxX = rect.right.toFloat()
                            if (rect.bottom > maxY) maxY = rect.bottom.toFloat()
                        }
                    }

                    if (maxX > minX && maxY > minY && w > 0 && h > 0) {
                        val padX = (maxX - minX) * 0.06f
                        val padY = (maxY - minY) * 0.04f
                        val normLeft = ((minX - padX) / w).coerceIn(0.0f, 0.9f)
                        val normTop = ((minY - padY) / h).coerceIn(0.0f, 0.9f)
                        val normRight = ((maxX + padX) / w).coerceIn(normLeft + 0.1f, 1.0f)
                        val normBottom = ((maxY + padY) / h).coerceIn(normTop + 0.1f, 1.0f)
                        continuation.resume(android.graphics.RectF(normLeft, normTop, normRight, normBottom))
                    } else {
                        continuation.resume(null)
                    }
                }
            }
            .addOnFailureListener {
                continuation.resume(null)
            }
    }

    private data class PhysicalLine(
        val text: String,
        val top: Int,
        val bottom: Int,
        val left: Int,
        val right: Int
    )

    private fun reconstructTextByLines(visionText: com.google.mlkit.vision.text.Text): String {
        val allLines = mutableListOf<PhysicalLine>()
        for (block in visionText.textBlocks) {
            for (line in block.lines) {
                val box = line.boundingBox
                if (box != null && line.text.isNotBlank()) {
                    allLines.add(PhysicalLine(line.text.trim(), box.top, box.bottom, box.left, box.right))
                }
            }
        }

        if (allLines.isEmpty()) return visionText.text

        val sortedLines = allLines.sortedBy { it.top }
        val rows = mutableListOf<MutableList<PhysicalLine>>()
        for (line in sortedLines) {
            val matchingRow = rows.firstOrNull { row ->
                val avgTop = row.map { it.top }.average()
                val avgHeight = row.map { it.bottom - it.top }.average().coerceAtLeast(10.0)
                kotlin.math.abs(line.top - avgTop) < avgHeight * 0.70
            }
            if (matchingRow != null) {
                matchingRow.add(line)
            } else {
                rows.add(mutableListOf(line))
            }
        }

        return rows.joinToString("\n") { row ->
            row.sortedBy { it.left }.joinToString("   ") { it.text }
        }
    }

    // ---------- Date extraction ----------
    // Output is always the app-canonical "MMM dd, yyyy" so downstream screens
    // (extraction check, cost allocation, AddExpense) can use it directly.

    private val dateKeywordRegex = Regex("""\b(DATUM|DATE|ISSUED|BENUTZT)\b""", RegexOption.IGNORE_CASE)

    // ISO: yyyy-mm-dd (dot variant also seen on some POS systems)
    private val isoDateRegex = Regex("""\b(\d{4})[-/.](\d{1,2})[-/.](\d{1,2})\b""")
    // Numeric d.m.y / d-m-y with 2- or 4-digit year (dot = German day-first)
    private val numericDateRegex = Regex("""\b(\d{1,2})([./-])(\d{1,2})\2(\d{4}|\d{2})\b""")
    // "Nov 30, 2026" / "Nov 30 2026" (US) or "30 November 2026" (EU)
    private val monthFirstRegex = Regex("""\b([A-Za-z]{3,9})\.?\s+(\d{1,2})(?:st|nd|rd|th)?\.?,?\s+(\d{4})\b""")
    private val dayFirstRegex = Regex("""\b(\d{1,2})\.?\s+([A-Za-z]{3,9})\.?\s+(\d{4})\b""")

    private val monthNames: Map<String, Int> = mapOf(
        "jan" to 1, "januar" to 1, "february" to 2, "feb" to 2, "februar" to 2,
        "mar" to 3, "mär" to 3, "march" to 3, "märz" to 3, "apr" to 4, "april" to 4,
        "may" to 5, "mai" to 5, "jun" to 6, "june" to 6, "juni" to 6, "jul" to 7,
        "july" to 7, "juli" to 7, "aug" to 8, "august" to 8, "sep" to 9, "sept" to 9,
        "september" to 9, "oct" to 10, "okt" to 10, "october" to 10, "oktober" to 10,
        "nov" to 11, "november" to 11, "dec" to 12, "dez" to 12, "december" to 12, "dezember" to 12
    )

    private fun resolveTwoDigitYear(y: Int): Int = if (y < 70) 2000 + y else 1900 + y

    private fun buildDate(y: Int, m: Int, d: Int): String? {
        if (m !in 1..12) return null
        val maxDay = when (m) {
            1, 3, 5, 7, 8, 10, 12 -> 31
            4, 6, 9, 11 -> 30
            else -> if ((y % 4 == 0 && y % 100 != 0) || y % 400 == 0) 29 else 28
        }
        if (d !in 1..maxDay) return null
        val currentYear = java.time.LocalDate.now().year
        if (y > currentYear + 1 || y < 1990) return null // receipt dates are recent
        val out = java.time.format.DateTimeFormatter.ofPattern("MMM dd, yyyy", java.util.Locale.US)
        return try {
            java.time.LocalDate.of(y, m, d).format(out)
        } catch (_: Exception) {
            null
        }
    }

    /** Parses one raw date candidate into the canonical display string, or null.
     *  Dot-separated numbers are read day-first (German convention). For slash/dash
     *  a day > 12 forces day-first; a month > 12 forces month-first; anything
     *  ambiguous defaults to day-first (European user base). */
    private fun normalizeReceiptDate(raw: String): String? {
        // "#kw#" marks a 2-digit-year dot date that was only accepted because it
        // sat on a DATUM/DATE keyword line; strip the marker before matching.
        val cleaned = raw.removePrefix("#kw#")
        isoDateRegex.matchEntire(cleaned)?.let { m ->
            return buildDate(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
        }
        monthFirstRegex.matchEntire(cleaned)?.let { m ->
            val month = monthNames[m.groupValues[1].lowercase(java.util.Locale.ROOT).take(3)]
                ?: monthNames[m.groupValues[1].lowercase(java.util.Locale.ROOT)]
            if (month != null) return buildDate(m.groupValues[3].toInt(), month, m.groupValues[2].toInt())
        }
        dayFirstRegex.matchEntire(cleaned)?.let { m ->
            val month = monthNames[m.groupValues[2].lowercase(java.util.Locale.ROOT).take(3)]
                ?: monthNames[m.groupValues[2].lowercase(java.util.Locale.ROOT)]
            if (month != null) return buildDate(m.groupValues[3].toInt(), month, m.groupValues[1].toInt())
        }
        numericDateRegex.matchEntire(cleaned)?.let { m ->
            val a = m.groupValues[1].toInt()
            val sep = m.groupValues[2]
            val b = m.groupValues[3].toInt()
            val yearRaw = m.groupValues[4].toInt()
            val year = if (yearRaw < 100) resolveTwoDigitYear(yearRaw) else yearRaw
            return when {
                sep == "." -> {
                    // German day-first, but require a 4-digit year unless it came from
                    // a keyword line (callers pass raw only when confident)
                    if (yearRaw < 100 && !raw.startsWith("#kw#")) null
                    else buildDate(year, b, a)
                }
                a > 12 -> buildDate(year, b, a)                 // day-first
                b > 12 -> buildDate(year, a, b)                 // month-first
                else -> buildDate(year, b, a)                   // ambiguous → day-first
            }
        }
        return null
    }

    private fun extractReceiptDate(lines: List<String>): String {
        data class Candidate(val normalized: String, val hasKeyword: Boolean, val index: Int)

        val candidates = mutableListOf<Candidate>()
        for ((i, line) in lines.withIndex()) {
            val hasKeyword = dateKeywordRegex.containsMatchIn(line)
            val upper = line.uppercase()
            // Prices like "1.29" can masquerade as d.m.yy dates; only accept
            // 2-digit-year dot dates directly on a DATUM/DATE keyword line.
            val allowShortDotYear = hasKeyword && !Regex("""[€$£₹]|TOTAL|SUMME|NETTO|MWST""").containsMatchIn(upper)

            val rawCandidates = buildList {
                isoDateRegex.findAll(line).forEach { add(it.value) }
                monthFirstRegex.findAll(line).forEach { add(it.value) }
                dayFirstRegex.findAll(line).forEach { add(it.value) }
                numericDateRegex.findAll(line).forEach {
                    val isShortDotYear = it.groupValues[2] == "." && it.groupValues[4].length == 2
                    if (!isShortDotYear || allowShortDotYear) add(if (isShortDotYear) "#kw#" + it.value else it.value)
                }
            }
            for (raw in rawCandidates) {
                normalizeReceiptDate(raw)?.let { normalized ->
                    candidates.add(Candidate(normalized, hasKeyword, i))
                }
            }
        }

        return candidates.firstOrNull { it.hasKeyword }?.normalized
            ?: candidates.minByOrNull { it.index }?.normalized
            ?: "Today"
    }

    private fun parseReceiptPrice(priceStr: String): Double {
        if (priceStr.isBlank()) return 0.0
        var cleaned = priceStr.trim()
        cleaned = cleaned.replace(Regex("""[€$£₹]|EUR|USD|GBP|INR"""), "").trim()
        val isNegative = cleaned.startsWith("-") || cleaned.endsWith("-") || cleaned.contains("–") || cleaned.contains("—") || (cleaned.startsWith("(") && cleaned.endsWith(")"))
        val absCleaned = cleaned
            .replace("-", "")
            .replace("–", "")
            .replace("—", "")
            .replace("(", "")
            .replace(")", "")
            .trim()
        val normalized = if (absCleaned.contains(",") && absCleaned.contains(".")) {
            val lastComma = absCleaned.lastIndexOf(',')
            val lastDot = absCleaned.lastIndexOf('.')
            if (lastComma > lastDot) {
                absCleaned.replace(".", "").replace(",", ".")
            } else {
                absCleaned.replace(",", "")
            }
        } else if (absCleaned.contains(",")) {
            absCleaned.replace(",", ".")
        } else {
            absCleaned
        }
        val value = normalized.toDoubleOrNull() ?: 0.0
        return if (isNegative) -value else value
    }

    fun parseReceiptText(text: String, ocrConfidence: Float? = null): ExtractedReceipt {
        val lines = text.split("\n").asSequence().map { it.trim() }.filter { it.isNotBlank() }.toList()
        if (lines.isEmpty()) {
            return ExtractedReceipt(
                merchantName = "Unrecognized Receipt",
                date = "Today",
                totalAmount = 0.0,
                subtotal = 0.0,
                taxAmount = 0.0,
                tipAmount = 0.0,
                lineItems = emptyList(),
                currency = Currencies.EUR,
                confidenceScore = 0.0f
            )
        }

        val detectedCurrency = detectCurrency(text)
        val fullTextUpper = text.uppercase()
        val words = fullTextUpper.split(Regex("""\s+"""))

        val subtotalKeywords = setOf("SUBTOTAL", "SUB TOTAL", "SUB-TOTAL", "ZWISCHENSUMME", "SOUS-TOTAL", "PARZIALE", "NET", "NETTO")
        val totalKeywords = setOf("TOTAL", "BALANCE", "AMOUNT DUE", "GRAND TOTAL", "SUMME", "GESAMT", "ENDBETRAG", "PAYABLE", "MONTANT", "TOTALE", "IMPORTO", "PAGO", "TOTAAL")
        val taxBreakdownKeywords = setOf("TAX", "VAT", "MWST", "UST", "STEUER", "CGST", "SGST", "IGST", "TVA", "IVA", "BTW", "GST")
        val tipKeywords = setOf("TIP", "GRATUITY", "SERVICE", "TRINKGELD", "POURBOIRE", "SERVIZIO")
        val paymentKeywords = setOf("CARD", "VISA", "MASTERCARD", "AMEX", "CREDIT", "DEBIT", "CASH", "PAYMENT", "PAID", "CHANGE", "TENDER", "EFTPOS", "APPLE PAY", "GOOGLE PAY", "BARZAHLUNG", "KARTE", "GUTHABEN", "ESPACE", "EFFECTUE", "CARTA", "CONTANTI", "CONTANT")
        val codeKeywords = setOf("CODE", "ARTIKEL", "ART.", "ITEM NO", "SKU", "PLU", "EAN", "BARCODE", "POS", "REF", "ID:")
        val discountKeywords = setOf("RABATT", "DISCOUNT", "RABAT", "RAB", "REDUKTION", "SAVINGS", "GUTSCHEIN", "COUPON", "APP PREIS", "OFF", "NACHLASS", "PROMO", "PROMOTIONAL", "SPECIAL", "OFFER", "REBATE", "CREDIT", "REDUCTION", "SCONTO", "DESCUENTO", "KORTING", "SPAREN", "AKTION", "ANGEBOT", "ERMÄSSIGUNG", "MEMBER PRICE", "GUTSCHRIFT", "STORNO", "ANRECHNUNG")
        val companySuffixes = setOf("GMBH", "AG", "E.K.", "INC", "LLC", "LTD", "CORP", "CO", "HANDELS", "SUPERMARKET", "MARKET")
        val addressTerms = setOf("STREET", "ST", "AVENUE", "AVE", "ROAD", "RD", "BOULEVARD", "BLVD", "DRIVE", "DR", "LANE", "LN", "WAY", "SUITE", "STE", "UNIT", "FLOOR", "FL", "HIGHWAY", "HWY", "PARKWAY", "PKWY", "BOX", "ZIP", "POSTAL", "CITY", "STATE")
        val nonMerchantTerms = setOf("TABLE", "GUEST", "SERVER", "RECEIPT", "INVOICE", "CHECK", "DATE", "TIME", "REGISTER", "TERMINAL", "CASHIER", "WELCOME", "TICKET", "ORDER", "CASH", "CARD", "STORE", "BRANCH", "SHOP", "LOCATION", "MANAGER", "TEL", "PHONE", "FAX", "MOBILE", "WWW", "HTTP", "HTTPS", "COM", "ORG", "NET", "THANK", "THANKS", "VISIT", "CUSTOMER", "DUPLICATE", "ORIGINAL", "DATUM", "UHRZEIT", "BEDIENER", "KASSE", "KUNDE", "KUNDENNUMMER", "BELEG", "BON", "FILIALE", "RÜCKGELD", "RUECKGELD", "GEGEBEN", "MEHRWERTSTEUER", "NETTO", "BRUTTO", "SUMME", "GESAMT", "STEUERNUMMER", "GEBEN")

        val priceRegex = Regex("""([€$£₹]?\s*-?\s*\d+[.,]\d{1,2}\s*-?|[€$£₹]?\s*\(\s*\d+[.,]\d{1,2}\s*\))""")

        fun cleanMerchantLine(line: String): String {
            var s = line.trim()
            s = s.replace(Regex("""^[*\s\-_=:#~!]+"""), "").replace(Regex("""[*\s\-_=:#~!]+$"""), "").trim()
            val prefixes = listOf("WELCOME TO ", "WELCOME ", "THANK YOU FOR SHOPPING AT ", "THANK YOU FOR VISITING ", "THANKS FOR VISITING ")
            for (p in prefixes) {
                if (s.uppercase().startsWith(p)) {
                    s = s.substring(p.length).trim()
                    break
                }
            }
            return s
        }

        var merchant = ""
        // Priority 1: Check for company name or store suffix in top lines
        for (line in lines.take(8)) {
            val cleanedLine = cleanMerchantLine(line)
            val upper = cleanedLine.uppercase()
            val wordsInLine = upper.split(Regex("""\s+""")).map { it.replace(Regex("""[^A-Z0-9]"""), "") }.filter { it.isNotBlank() }
            val hasPrice = priceRegex.containsMatchIn(cleanedLine)
            val hasDate = upper.contains(Regex("""\d{1,2}[/-]\d{1,2}[/-]\d{2,4}"""))
            val hasAddress = addressTerms.any { wordsInLine.contains(it) }

            if (cleanedLine.length > 2 && !hasPrice && !hasDate && !hasAddress) {
                if (companySuffixes.any { wordsInLine.contains(it) }) {
                    merchant = cleanedLine
                    break
                }
            }
        }

        // Priority 2: General merchant line matching
        if (merchant.isBlank()) {
            for (line in lines.take(8)) {
                val cleanedLine = cleanMerchantLine(line)
                val upper = cleanedLine.uppercase()
                val wordsInLine = upper.split(Regex("""\s+""")).map { it.replace(Regex("""[^A-Z0-9]"""), "") }.filter { it.isNotBlank() }

                val hasAddressTerm = addressTerms.any { term -> wordsInLine.contains(term) || upper.contains(" $term") }
                val hasPhoneOrWeb = upper.contains("TEL") || upper.contains("PHONE") || upper.contains("FAX") || upper.contains("WWW.") || upper.contains(".COM") || upper.contains("HTTP") || Regex("""\(\d{3}\)|\d{3}-\d{3}""").containsMatchIn(upper)
                val hasStoreOrOrderMarker = upper.contains("STORE #") || upper.contains("STORE#") || upper.contains("RECEIPT #") || upper.contains("INVOICE #") || upper.contains("CHECK #") || upper.contains("ORDER #") || upper.contains("TAX ID") || upper.contains("VAT ID") || upper.contains("GSTIN")
                val hasDate = upper.contains(Regex("""\d{1,2}[/-]\d{1,2}[/-]\d{2,4}""")) || upper.contains(Regex("""\d{4}[/-]\d{2}[/-]\d{2}"""))
                val hasPrice = priceRegex.containsMatchIn(cleanedLine)

                val isNonMerchantLine = totalKeywords.any { upper.contains(it) } ||
                        paymentKeywords.any { upper.contains(it) } ||
                        taxBreakdownKeywords.any { upper.contains(it) } ||
                        subtotalKeywords.any { upper.contains(it) } ||
                        tipKeywords.any { upper.contains(it) } ||
                        nonMerchantTerms.any { term -> wordsInLine.contains(term) || upper == term }

                if (cleanedLine.length > 2 && !hasAddressTerm && !hasPhoneOrWeb && !hasStoreOrOrderMarker && !hasDate && !hasPrice && !isNonMerchantLine) {
                    merchant = cleanedLine
                    break
                }
            }
        }

        if (merchant.isBlank()) {
            merchant = lines.take(6).map { cleanMerchantLine(it) }.firstOrNull { it.length > 2 && !priceRegex.containsMatchIn(it) } ?: "Scanned Merchant"
        }

        // Pass 1: Find authoritative total, subtotal, tax, tip
        var extractedTotal = 0.0
        var extractedSubtotal = 0.0
        var extractedTax = 0.0
        var extractedTip = 0.0
        var bestTotalScore = -1

        // Classification must use WHOLE WORDS, never substrings: "TAXI RIDE",
        // "INTERNET" or "TOTAL INCL. MWST" must not be swallowed by "TAX" or
        // "NET". Receipts like "TOTAL TTC" / "GESAMT INKL. MWST" deliberately
        // mention tax on the grand-total line — the total keyword wins there.
        fun wordsOf(text: String): List<String> =
            text.uppercase().split(Regex("""\s+""")).map { it.replace(Regex("""[^A-Z0-9]"""), "") }.filter { it.isNotBlank() }
        fun phraseOf(text: String): String = text.uppercase().replace(Regex("""\s+"""), " ")

        fun containsAnyWord(text: String, keywords: Set<String>): Boolean {
            val words = wordsOf(text)
            // Normalize the keyword set the same way the tokens were built:
            // punctuation removed WITHIN a word ("SUB-TOTAL" → "SUBTOTAL"),
            // but multi-word keywords stay phrases matched word-adjacent —
            // splitting "SUB TOTAL" into bare "TOTAL" made every grand-total
            // line classify as subtotal.
            val normalized = keywords.map { kw ->
                kw.uppercase().replace(Regex("""[^A-Z0-9 ]"""), "").trim()
            }.filter { it.isNotBlank() }
            return normalized.any { kw ->
                if (kw.contains(' ')) {
                    val phraseWords = kw.split(' ').filter { it.isNotBlank() }
                    words.size >= phraseWords.size &&
                            words.windowed(phraseWords.size).any { it == phraseWords }
                } else {
                    words.any { w -> w == kw || (kw.length >= 4 && w.startsWith(kw)) }
                }
            }
        }

        // "TOTALE INCL. TAX"-style qualifier — the line IS the grand total even
        // though it mentions a tax keyword.
        val totalQualifierTerms = setOf("TTC", "INKL", "INCL", "BRUTTO", "GROSS", "PAID", "PAYABLE")
        val singleTotalKeywords = totalKeywords.filter { !it.contains(' ') }.toSet()
        val singleTaxKeywords = taxBreakdownKeywords.toSet()
        fun isTaxDominantLine(text: String): Boolean {
            // A tax word IMMEDIATELY AFTER the total word ("TOTAL TAX 2.04")
            return wordsOf(text).zipWithNext().any { (a, b) ->
                singleTotalKeywords.contains(a) &&
                        singleTaxKeywords.any { b == it || (it.length >= 4 && b.startsWith(it)) }
            }
        }

        for (i in lines.indices) {
            val line = lines[i]
            val upper = line.uppercase()
            val matches = priceRegex.findAll(line).toList()
            if (matches.isNotEmpty()) {
                val lastPriceStr = matches.last().groupValues[1]
                val price = parseReceiptPrice(lastPriceStr)
                if (price > 0.0) {
                    if (containsAnyWord(upper, subtotalKeywords)) {
                        extractedSubtotal = price
                    } else if (containsAnyWord(upper, tipKeywords)) {
                        extractedTip = price
                    } else if (containsAnyWord(upper, taxBreakdownKeywords)) {
                        val totalWordPresent = containsAnyWord(upper, totalKeywords)
                        val qualifierOnLine = totalQualifierTerms.any { wordsOf(upper).contains(it) }
                        if (totalWordPresent && !isTaxDominantLine(upper) && (qualifierOnLine || extractedTotal == 0.0)) {
                            // "TOTAL INCL. MWST" / "TOTAL TTC" — the grand total.
                            var score = if (upper.contains("GRAND TOTAL") || upper.contains("ENDBETRAG")) 5 else 4
                            if (score > bestTotalScore) {
                                bestTotalScore = score
                                extractedTotal = price
                            } else if (score == bestTotalScore && price > extractedTotal) {
                                extractedTotal = price
                            }
                        } else if (price < extractedTotal || extractedTotal == 0.0) {
                            // Tax-rate rows repeat ("MWST 7%", "MWST 19%") — the
                            // real tax total is their SUM, so accumulate instead of
                            // letting the last row overwrite earlier ones.
                            extractedTax = com.finance.splitup.domain.MoneyMath.round2(extractedTax + price)
                        }
                    } else {
                        var score = 0
                        if (upper.contains("GRAND TOTAL") || upper.contains("ENDBETRAG")) score = 5
                        else if (upper.contains("TOTAL") || upper.contains("GESAMT") || upper.contains("SUMME")) score = 4
                        else if (upper.contains("BALANCE") || upper.contains("AMOUNT DUE")) score = 3
                        else if (i >= lines.size - 3) score = 2

                        if (score > bestTotalScore) {
                            bestTotalScore = score
                            extractedTotal = price
                        } else if (score == bestTotalScore && price > extractedTotal) {
                            extractedTotal = price
                        }
                    }
                }
            }
        }

        // Sanity: a tax bigger than (or equal to) the whole total is a misread
        // (the grand total itself got tagged as tax). Drop it — expectedTotal on
        // the review screen must never double-count the total line.
        if (extractedTax > 0.0 && extractedTotal > 0.0 && extractedTax >= extractedTotal - 0.005) {
            extractedTax = 0.0
        }

        // Check if total/tax/subtotal keyword is on line i and price is on line i + 1.
        // Only for keyword lines with NO price of their own — otherwise a
        // bare payment line ("BAR 30,00") under a keyword line that already
        // carried its price would overwrite the extracted total.
        for (i in 0 until lines.size - 1) {
            val upper = lines[i].uppercase()
            if (priceRegex.containsMatchIn(lines[i])) continue
            val nextMatches = priceRegex.findAll(lines[i + 1]).toList()
            if (nextMatches.isNotEmpty()) {
                val price = parseReceiptPrice(nextMatches.last().groupValues[1])
                if (price > 0.0) {
                    when {
                        containsAnyWord(upper, totalKeywords) && price > extractedTotal -> extractedTotal = price
                        containsAnyWord(upper, taxBreakdownKeywords) && price < extractedTotal && extractedTax <= 0.0 -> extractedTax = price
                        containsAnyWord(upper, subtotalKeywords) && extractedSubtotal == 0.0 -> extractedSubtotal = price
                        containsAnyWord(upper, tipKeywords) && extractedTip == 0.0 -> extractedTip = price
                    }
                }
            }
        }

        fun cleanItemName(raw: String): String {
            var name = raw
                .replace(Regex("""[$€£₹]"""), "")
                .replace(Regex("""\b(USD|EUR|GBP|INR|RS)\b""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""^[*\s\-_=:#~!.+]+"""), "")
                .replace(Regex("""[*\s\-_=:#~!.+]+$"""), "")
                .trim()

            name = name.replace(Regex("""^\d+([.,]\d+)?\s*(lb|kg|g|oz|pk|ea|pcs|pc|ct)?\s*(@|at|\*|[xX]|/(lb|kg|g|oz|pk|ea|pcs|pc|ct))\s*(\$?\d+([.,]\d{1,2})?)?\s*(/(lb|kg|g|oz|pk|ea|pcs|pc|ct))?\s*""", RegexOption.IGNORE_CASE), "")
            name = name.replace(Regex("""^\d+\s*[xX*]\s*"""), "")
            name = name.replace(Regex("""@\s*\$?\d+([.,]\d{1,2})?(/.*)?"""), "")
            name = name.replace(Regex("""/\s*(lb|kg|g|oz|pk|ea|pcs|pc|ct)\b""", RegexOption.IGNORE_CASE), "")
            name = name.replace(Regex("""^(SKU|PLU|ITEM)?\s*#?\s*\d{5,}\s+""", RegexOption.IGNORE_CASE), "")
            name = name.replace(Regex("""^\d{1,3}\s+(?=[A-Za-z])"""), "")

            return name
                .replace(Regex("""^[*\s\-_=:#~!.+]+"""), "")
                .replace(Regex("""[*\s\-_=:#~!.+]+$"""), "")
                .trim()
        }

        // Pass 2: Extract item and discount lines
        val items = mutableListOf<ReceiptLineItem>()
        var skipNext = false
        for (i in lines.indices) {
            if (skipNext) {
                skipNext = false
                continue
            }
            val line = lines[i]
            val upperLine = line.uppercase()
            // QA defect #25: date and time lines were parsed as items because the
            // date "18.11.2026" looks like a price. Skip any line that carries a
            // date or a clock time.
            if (Regex("""\d{1,2}[./]\d{1,2}[./]\d{2,4}""").containsMatchIn(line) ||
                Regex("""\b\d{1,2}:\d{2}\b""").containsMatchIn(line)
            ) {
                continue
            }
            val matches = priceRegex.findAll(line).toList()

            var itemName = ""
            var itemPrice = 0.0

            if (matches.isNotEmpty()) {
                val lastMatch = matches.last()
                val price = parseReceiptPrice(lastMatch.groupValues[1])
                if (price != 0.0) {
                    val textBeforePrice = line.substring(0, lastMatch.range.first)
                    itemName = cleanItemName(textBeforePrice)
                    itemPrice = price
                    // Whole-word discount matching: substring matching flagged
                    // benign item names — "COFFEE" contains "OFF" — turning
                    // them into negative discount rows.
                    val isDiscount = containsAnyWord(upperLine, discountKeywords) || line.startsWith("-") || line.contains(" -") || price < 0.0
                    if (isDiscount && itemPrice > 0.0) {
                        itemPrice = -itemPrice
                    }
                }
            } else if (i < lines.size - 1) {
                val nextMatches = priceRegex.findAll(lines[i + 1]).toList()
                if (nextMatches.isNotEmpty()) {
                    val nextLastMatch = nextMatches.last()
                    val price = parseReceiptPrice(nextLastMatch.groupValues[1])
                    val nextTextBefore = lines[i + 1].substring(0, nextLastMatch.range.first)
                    val cleanedNextBefore = cleanItemName(nextTextBefore)
                    if (price != 0.0 && cleanedNextBefore.isBlank()) {
                        itemName = cleanItemName(line)
                        itemPrice = price
                        val isDiscount = containsAnyWord(upperLine, discountKeywords) || lines[i+1].startsWith("-") || lines[i+1].contains(" -") || price < 0.0
                        if (isDiscount && itemPrice > 0.0) {
                            itemPrice = -itemPrice
                        }
                        skipNext = true
                    }
                }
            }

            if (itemPrice != 0.0 && itemName.isNotBlank()) {
                val wordsInUpperLine = upperLine.split(Regex("""\s+""")).map { it.replace(Regex("""[^A-Z0-9]"""), "") }.filter { it.isNotBlank() }
                val isSubtotal = subtotalKeywords.any { wordsInUpperLine.contains(it) || upperLine.contains("SUB TOTAL") || upperLine.contains("SUB-TOTAL") }
                val isTotalLine = !isSubtotal && totalKeywords.any { wordsInUpperLine.contains(it) || upperLine.contains("GRAND TOTAL") || upperLine.contains("AMOUNT DUE") }
                // QA defect #25: word equality missed "CARD(AMEX)" (one token) and
                // the German "7,00 % B" tax line. Match with word boundaries and
                // treat a percentage line as a tax line.
                fun hasWord(text: String, word: String) =
                    Regex("""\b""" + Regex.escape(word) + """\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)
                val isTaxLine = taxBreakdownKeywords.any { hasWord(upperLine, it) } ||
                    Regex("""\d+[.,]?\d*\s*%""").containsMatchIn(upperLine)
                val isTipLine = tipKeywords.any { hasWord(upperLine, it) }
                val isPaymentLine = paymentKeywords.any { hasWord(upperLine, it) || upperLine.contains("APPLE PAY") || upperLine.contains("GOOGLE PAY") }

                val nameWithoutCode = codeKeywords.fold(itemName) { acc, kw ->
                    acc.replace(Regex("""\b""" + Regex.escape(kw) + """\b""", RegexOption.IGNORE_CASE), "")
                }.replace(Regex("""[#:\s]"""), "")
                val isCodeLine = codeKeywords.any { wordsInUpperLine.contains(it) || upperLine.startsWith(it) } && nameWithoutCode.matches(Regex("""^\d*$"""))

                val isAddressOrSystem = addressTerms.any { wordsInUpperLine.contains(it) } || (nonMerchantTerms.any { wordsInUpperLine.contains(it) } && !upperLine.contains("ORGANIC"))
                val followsTotalLabel = i > 0 && totalKeywords.any { lines[i - 1].uppercase().contains(it) }

                val isPureNumberOrCode = itemName.matches(Regex("""^[\d\s\-_.:/#]+$"""))
                // QA defect #25: a row whose "name" holds only a price column
                // ("6,99 1 0,21 B") is not a product. Require two letters.
                val hasProductName = itemName.count { it.isLetter() } >= 2
                if (!isSubtotal && !isTotalLine && !isTaxLine && !isTipLine && !isPaymentLine && !isCodeLine && !isAddressOrSystem && !followsTotalLabel && !isPureNumberOrCode && hasProductName) {
                    if (items.none { it.name.equals(itemName, ignoreCase = true) && kotlin.math.abs(it.price - itemPrice) < 0.01 }) {
                        items.add(ReceiptLineItem(name = itemName, price = itemPrice))
                    }
                }
            }
        }

        val extractedDate = extractReceiptDate(lines)

        if (extractedTotal == 0.0 && items.isNotEmpty()) {
            extractedTotal = items.sumOf { it.price }
        }
        if (extractedTotal == 0.0 && items.isEmpty()) {
            items.add(ReceiptLineItem(name = "General Purchase", price = 0.0))
        } else if (extractedTotal > 0.0 && items.isEmpty()) {
            items.add(ReceiptLineItem(name = "General Purchase", price = extractedTotal))
        }

        if (extractedSubtotal == 0.0 && items.isNotEmpty() && extractedTax > 0.0) {
            extractedSubtotal = com.finance.splitup.domain.MoneyMath.round2(extractedTotal - extractedTax - extractedTip)
        }

        val heuristicConfidence = if (lines.size > 5 && extractedTotal > 0.0 && items.isNotEmpty()) 0.98f else 0.88f
        // Blend real OCR confidence (70%) with parse quality (30%); fall back
        // to the heuristic alone when the model does not report confidence.
        val confidence = if (ocrConfidence != null) {
            (ocrConfidence * 0.7f + heuristicConfidence * 0.3f).coerceIn(0f, 1f)
        } else {
            heuristicConfidence
        }

        return ExtractedReceipt(
            merchantName = merchant,
            date = extractedDate,
            totalAmount = extractedTotal,
            subtotal = extractedSubtotal,
            taxAmount = extractedTax,
            tipAmount = extractedTip,
            lineItems = items,
            currency = detectedCurrency,
            confidenceScore = confidence
        )
    }
}

/**
 * Gap #27: the currency of a scanned receipt. Covers every currency the app
 * offers instead of only EUR/USD/GBP/INR, so a CHF or CAD receipt is no longer
 * stored as EUR. A bare ¥ is read as JPY; an explicit CNY/RMB wins.
 */
internal fun detectCurrency(text: String): String {
    val upper = text.uppercase()
    val words = upper.split(Regex("""\s+"""))
    fun hasAny(vararg values: String) = values.any { words.contains(it) }

    return when {
        upper.contains("CHF") || hasAny("FRANKEN", "SCHWEIZERFRANKEN") -> Currencies.CHF
        hasAny("CAD") || upper.contains("CA$") -> Currencies.CAD
        hasAny("AUD") || upper.contains("A$") -> Currencies.AUD
        hasAny("SGD") || upper.contains("S$") -> Currencies.SGD
        hasAny("AED", "DIRHAM", "DIRHAMS") -> Currencies.AED
        hasAny("CNY", "RMB", "YUAN") -> Currencies.CNY
        hasAny("JPY", "YEN") || upper.contains("¥") -> Currencies.JPY
        upper.contains("₹") || hasAny("INR", "RUPEE", "RUPEES", "RS.") ||
            Regex("""\bRS\b""").containsMatchIn(upper) -> Currencies.INR
        upper.contains("£") || hasAny("GBP", "POUND", "POUNDS") -> Currencies.GBP
        hasAny("USD", "DOLLAR", "DOLLARS") || upper.contains("$") -> Currencies.USD
        upper.contains("€") || hasAny("EUR", "EURO", "EUROS") -> Currencies.EUR
        else -> Currencies.EUR
    }
}
