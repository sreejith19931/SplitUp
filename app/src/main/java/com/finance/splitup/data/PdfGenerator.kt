package com.finance.splitup.data

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import com.finance.splitup.R
import com.finance.splitup.domain.CalculateGroupSettlementsUseCase
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDate

object PdfGenerator {

    /**
     * A date inside the PDF: the plain device form, never a word like "Today".
     * A statement must read the same in six months.
     */
    private fun pdfDate(date: String, updatedAt: Long = 0L): String =
        LocaleFormats.mediumDate(DateUtils.parseExpenseDate(date, updatedAt))

    /**
     * Settlement lines for a group in the full-app summary. Extracted so the
     * same canonical settlement engine and unit tests drive both the screen
     * and the PDF.
     */
    fun summarySettlements(
        group: Group,
        currentUserName: String = "You",
        currentUserEmail: String = ""
    ): List<Settlement> {
        val groupCurrency = group.expenses.firstOrNull()?.currency ?: Currencies.EUR
        return CalculateGroupSettlementsUseCase().calculateSettlements(
            group = group,
            targetCurrency = groupCurrency,
            currentUserName = currentUserName,
            currentUserEmail = currentUserEmail
        )
    }

    fun generateFullAppSummaryPdf(
        context: Context,
        expenses: List<Expense>,
        groups: List<Group>,
        investments: List<com.finance.splitup.data.db.InvestmentEntity> = emptyList(),
        currentUserName: String = "You",
        currentUserEmail: String = ""
    ): File? {
        return try {
            val pdfDocument = PdfDocument()
            var pageNumber = 1
            var pageInfo = PdfDocument.PageInfo.Builder(595, 842, pageNumber).create()
            var page = pdfDocument.startPage(pageInfo)
            var canvas: Canvas = page.canvas

            val primaryNavy = Color.rgb(30, 64, 175)
            val altRowBg = Color.rgb(248, 250, 252)
            val borderGray = Color.rgb(226, 232, 240)

            // The text of the report comes from resources, so a German phone
            // prints a German PDF.
            val titleText = context.getString(R.string.pdf_full_title)
            val generatedText = context.getString(
                R.string.pdf_generated_on,
                LocaleFormats.mediumDate(LocalDate.now())
            )
            val expensesHeading = context.getString(R.string.pdf_section_expenses, expenses.size)
            val investmentsHeading = context.getString(R.string.pdf_section_investments, investments.size)
            val settlementsHeading = context.getString(R.string.pdf_section_settlements)
            val groupHeadingFormat = context.getString(R.string.pdf_group_heading)
            val paidByFormat = context.getString(R.string.pdf_paid_by)
            val groupLineFormat = context.getString(R.string.pdf_group_line)
            val allSettledText = context.getString(R.string.pdf_all_settled)
            val paymentFormat = context.getString(R.string.pdf_payment_people)

            fun drawHeader(cv: Canvas) {
                val bannerPaint = Paint().apply { color = primaryNavy }
                cv.drawRect(0f, 0f, 595f, 75f, bannerPaint)

                val titlePaint = Paint().apply {
                    color = Color.WHITE
                    textSize = 20f
                    isFakeBoldText = true
                }
                cv.drawText(titleText, 40f, 45f, titlePaint)

                val subtitlePaint = Paint().apply {
                    color = Color.rgb(226, 232, 240)
                    textSize = 10f
                }
                cv.drawText(generatedText, 40f, 62f, subtitlePaint)
            }

            drawHeader(canvas)
            var y = 100f

            val sectionPaint = Paint().apply {
                color = primaryNavy
                textSize = 14f
                isFakeBoldText = true
            }

            canvas.drawText(expensesHeading, 40f, y, sectionPaint)
            y += 20f

            val bodyPaint = Paint().apply {
                color = Color.rgb(30, 41, 59)
                textSize = 10f
            }
            val borderPaint = Paint().apply {
                color = borderGray
                strokeWidth = 1f
                style = Paint.Style.STROKE
            }
            val altBgPaint = Paint().apply { color = altRowBg }

            for ((index, exp) in expenses.withIndex()) {
                if (y > 730f) {
                    pdfDocument.finishPage(page)
                    pageNumber++
                    pageInfo = PdfDocument.PageInfo.Builder(595, 842, pageNumber).create()
                    page = pdfDocument.startPage(pageInfo)
                    canvas = page.canvas
                    drawHeader(canvas)
                    y = 100f
                }
                if (index % 2 == 1) {
                    canvas.drawRect(40f, y, 555f, y + 22f, altBgPaint)
                }
                canvas.drawRect(40f, y, 555f, y + 22f, borderPaint)
                canvas.drawText(exp.title.take(25), 50f, y + 15f, bodyPaint)
                canvas.drawText(exp.category.take(18), 220f, y + 15f, bodyPaint)
                canvas.drawText(pdfDate(exp.date, exp.updatedAt).take(12), 350f, y + 15f, bodyPaint)
                val sym = Currencies.getSymbol(exp.currency)
                canvas.drawText("$sym${LocaleFormats.fixed2(exp.amount)}", 470f, y + 15f, bodyPaint)
                y += 22f
            }

            if (investments.isNotEmpty()) {
                y += 20f
                if (y > 700f) {
                    pdfDocument.finishPage(page)
                    pageNumber++
                    pageInfo = PdfDocument.PageInfo.Builder(595, 842, pageNumber).create()
                    page = pdfDocument.startPage(pageInfo)
                    canvas = page.canvas
                    drawHeader(canvas)
                    y = 100f
                }
                canvas.drawText(investmentsHeading, 40f, y, sectionPaint)
                y += 20f

                for ((index, inv) in investments.withIndex()) {
                    if (y > 730f) {
                        pdfDocument.finishPage(page)
                        pageNumber++
                        pageInfo = PdfDocument.PageInfo.Builder(595, 842, pageNumber).create()
                        page = pdfDocument.startPage(pageInfo)
                        canvas = page.canvas
                        drawHeader(canvas)
                        y = 100f
                    }
                    if (index % 2 == 1) {
                        canvas.drawRect(40f, y, 555f, y + 22f, altBgPaint)
                    }
                    canvas.drawRect(40f, y, 555f, y + 22f, borderPaint)
                    canvas.drawText(inv.title.take(25), 50f, y + 15f, bodyPaint)
                    val catText = if (inv.brokerOrPlatform.isNotBlank()) "${inv.category} (${inv.brokerOrPlatform})" else inv.category
                    canvas.drawText(catText.take(22), 220f, y + 15f, bodyPaint)
                    canvas.drawText(pdfDate(inv.date, inv.updatedAt).take(12), 350f, y + 15f, bodyPaint)
                    val sym = Currencies.getSymbol(inv.currency)
                    canvas.drawText("$sym${LocaleFormats.fixed2(inv.amount)}", 470f, y + 15f, bodyPaint)
                    y += 22f
                }
            }

            y += 20f
            for (group in groups) {
                if (y > 700f) {
                    pdfDocument.finishPage(page)
                    pageNumber++
                    pageInfo = PdfDocument.PageInfo.Builder(595, 842, pageNumber).create()
                    page = pdfDocument.startPage(pageInfo)
                    canvas = page.canvas
                    drawHeader(canvas)
                    y = 100f
                }
                canvas.drawText(
                    String.format(groupHeadingFormat, group.name, group.type, group.members.size),
                    40f,
                    y,
                    sectionPaint
                )
                y += 18f

                for (ge in group.expenses) {
                    if (y > 730f) {
                        pdfDocument.finishPage(page)
                        pageNumber++
                        pageInfo = PdfDocument.PageInfo.Builder(595, 842, pageNumber).create()
                        page = pdfDocument.startPage(pageInfo)
                        canvas = page.canvas
                        drawHeader(canvas)
                        y = 100f
                    }
                    canvas.drawRect(40f, y, 555f, y + 20f, borderPaint)
                    canvas.drawText(ge.title.take(22), 50f, y + 14f, bodyPaint)
                    canvas.drawText(String.format(paidByFormat, ge.paidBy), 220f, y + 14f, bodyPaint)
                    canvas.drawText(pdfDate(ge.date).take(10), 370f, y + 14f, bodyPaint)
                    val gsym = Currencies.getSymbol(ge.currency)
                    canvas.drawText("$gsym${LocaleFormats.fixed2(ge.amount)}", 470f, y + 14f, bodyPaint)
                    y += 20f
                }
                y += 15f
            }

            y += 25f
            if (y > 680f) {
                pdfDocument.finishPage(page)
                pageNumber++
                pageInfo = PdfDocument.PageInfo.Builder(595, 842, pageNumber).create()
                page = pdfDocument.startPage(pageInfo)
                canvas = page.canvas
                drawHeader(canvas)
                y = 100f
            }
            canvas.drawText(settlementsHeading, 40f, y, sectionPaint)
            y += 20f

            for (group in groups) {
                val groupCurrency = group.expenses.firstOrNull()?.currency ?: Currencies.EUR
                val groupSymbol = Currencies.getSymbol(groupCurrency)
                val groupSettlements = summarySettlements(group, currentUserName, currentUserEmail)

                if (y > 720f) {
                    pdfDocument.finishPage(page)
                    pageNumber++
                    pageInfo = PdfDocument.PageInfo.Builder(595, 842, pageNumber).create()
                    page = pdfDocument.startPage(pageInfo)
                    canvas = page.canvas
                    drawHeader(canvas)
                    y = 100f
                }

                canvas.drawText(String.format(groupLineFormat, group.name), 50f, y, bodyPaint)
                y += 16f
                if (groupSettlements.isEmpty()) {
                    canvas.drawText(allSettledText, 70f, y, bodyPaint)
                    y += 18f
                } else {
                    for (s in groupSettlements) {
                        if (y > 730f) {
                            pdfDocument.finishPage(page)
                            pageNumber++
                            pageInfo = PdfDocument.PageInfo.Builder(595, 842, pageNumber).create()
                            page = pdfDocument.startPage(pageInfo)
                            canvas = page.canvas
                            drawHeader(canvas)
                            y = 100f
                        }
                        val money = "$groupSymbol${LocaleFormats.fixed2(s.amount)}"
                        canvas.drawText(String.format(paymentFormat, s.from, s.to, money), 70f, y, bodyPaint)
                        y += 18f
                    }
                }
                y += 10f
            }

            pdfDocument.finishPage(page)

            val file = File(context.cacheDir, "splitup_full_app_report.pdf")
            FileOutputStream(file).use { out ->
                pdfDocument.writeTo(out)
            }
            pdfDocument.close()
            file
        } catch (_: Exception) {
            null
        }
    }

    fun generateGroupStatementPdf(
        context: Context,
        group: Group,
        netBalances: Map<String, Double>,
        settlements: List<Settlement>
    ): File? {
        return try {
            val pdfDocument = PdfDocument()
            var pageNumber = 1
            var pageInfo = PdfDocument.PageInfo.Builder(595, 842, pageNumber).create()
            var page = pdfDocument.startPage(pageInfo)
            var canvas: Canvas = page.canvas

            val primaryNavy = Color.rgb(30, 64, 175)
            val headerBg = Color.rgb(241, 245, 249)
            val altRowBg = Color.rgb(248, 250, 252)
            val borderGray = Color.rgb(226, 232, 240)

            // Every label comes from resources, so a German phone prints a
            // German statement.
            val statementTitle = context.getString(R.string.pdf_statement_title, group.name.uppercase())
            val statementMeta = context.getString(
                R.string.pdf_statement_meta,
                group.type,
                group.members.joinToString(", ")
            )
            val expensesHeading = context.getString(R.string.pdf_statement_expenses, group.expenses.size)
            val colExpense = context.getString(R.string.pdf_col_expense)
            val colPaidBy = context.getString(R.string.pdf_col_paid_by)
            val colDate = context.getString(R.string.pdf_col_date)
            val colAmount = context.getString(R.string.pdf_col_amount)
            val balancesHeading = context.getString(R.string.pdf_statement_balances)
            val instructionsHeading = context.getString(R.string.pdf_statement_instructions)
            val allSettled = context.getString(R.string.pdf_all_settled_exclaim)
            val owedFormat = context.getString(R.string.pdf_owed)
            val owesFormat = context.getString(R.string.pdf_owes)
            val settledUp = context.getString(R.string.pdf_settled_up)
            val memberLineFormat = context.getString(R.string.pdf_member_line)
            val paymentFormat = context.getString(R.string.pdf_payment_people)

            fun drawHeader(cv: Canvas) {
                val bannerPaint = Paint().apply { color = primaryNavy }
                cv.drawRect(0f, 0f, 595f, 75f, bannerPaint)

                val titlePaint = Paint().apply {
                    color = Color.WHITE
                    textSize = 18f
                    isFakeBoldText = true
                }
                cv.drawText(statementTitle, 40f, 45f, titlePaint)

                val subtitlePaint = Paint().apply {
                    color = Color.rgb(226, 232, 240)
                    textSize = 10f
                }
                cv.drawText(statementMeta, 40f, 62f, subtitlePaint)
            }

            drawHeader(canvas)
            var y = 100f

            val sectionPaint = Paint().apply {
                color = primaryNavy
                textSize = 13f
                isFakeBoldText = true
            }
            val bodyPaint = Paint().apply {
                color = Color.rgb(30, 41, 59)
                textSize = 10f
            }
            val borderPaint = Paint().apply {
                color = borderGray
                strokeWidth = 1f
                style = Paint.Style.STROKE
            }
            val altBgPaint = Paint().apply { color = altRowBg }

            // 1. Group Expenses List
            canvas.drawText(expensesHeading, 40f, y, sectionPaint)
            y += 20f

            val headerRectPaint = Paint().apply { color = headerBg }
            canvas.drawRect(40f, y, 555f, y + 24f, headerRectPaint)
            canvas.drawRect(40f, y, 555f, y + 24f, borderPaint)

            val headerTextPaint = Paint().apply {
                color = Color.rgb(51, 65, 85)
                textSize = 10f
                isFakeBoldText = true
            }
            canvas.drawText(colExpense, 50f, y + 16f, headerTextPaint)
            canvas.drawText(colPaidBy, 230f, y + 16f, headerTextPaint)
            canvas.drawText(colDate, 360f, y + 16f, headerTextPaint)
            canvas.drawText(colAmount, 480f, y + 16f, headerTextPaint)
            y += 24f

            var totalExp = 0.0
            for ((idx, ge) in group.expenses.withIndex()) {
                if (y > 730f) {
                    pdfDocument.finishPage(page)
                    pageNumber++
                    pageInfo = PdfDocument.PageInfo.Builder(595, 842, pageNumber).create()
                    page = pdfDocument.startPage(pageInfo)
                    canvas = page.canvas
                    drawHeader(canvas)
                    y = 100f
                }
                if (idx % 2 == 1) {
                    canvas.drawRect(40f, y, 555f, y + 22f, altBgPaint)
                }
                canvas.drawRect(40f, y, 555f, y + 22f, borderPaint)
                canvas.drawText(ge.title.take(24), 50f, y + 15f, bodyPaint)
                canvas.drawText(ge.paidBy.take(16), 230f, y + 15f, bodyPaint)
                canvas.drawText(pdfDate(ge.date).take(12), 360f, y + 15f, bodyPaint)
                val sym = Currencies.getSymbol(ge.currency)
                canvas.drawText("$sym${LocaleFormats.fixed2(ge.amount)}", 480f, y + 15f, bodyPaint)
                totalExp += ge.amount
                y += 22f
            }

            // Total Summary Card
            y += 15f
            if (y > 720f) {
                pdfDocument.finishPage(page)
                pageNumber++
                pageInfo = PdfDocument.PageInfo.Builder(595, 842, pageNumber).create()
                page = pdfDocument.startPage(pageInfo)
                canvas = page.canvas
                drawHeader(canvas)
                y = 100f
            }

            val statementCurrencySymbol = Currencies.getSymbol(
                group.expenses.firstOrNull()?.currency ?: Currencies.EUR
            )

            // 2. Member Balances Section
            canvas.drawText(balancesHeading, 40f, y, sectionPaint)
            y += 20f

            for ((member, balance) in netBalances) {
                if (y > 730f) {
                    pdfDocument.finishPage(page)
                    pageNumber++
                    pageInfo = PdfDocument.PageInfo.Builder(595, 842, pageNumber).create()
                    page = pdfDocument.startPage(pageInfo)
                    canvas = page.canvas
                    drawHeader(canvas)
                    y = 100f
                }
                val balStr = if (balance > 0.01) {
                    String.format(owedFormat, "$statementCurrencySymbol${LocaleFormats.fixed2(balance)}")
                } else if (balance < -0.01) {
                    String.format(owesFormat, "$statementCurrencySymbol${LocaleFormats.fixed2(-balance)}")
                } else {
                    settledUp
                }
                canvas.drawText(String.format(memberLineFormat, member, balStr), 50f, y, bodyPaint)
                y += 18f
            }

            // 3. Settlement Instructions
            y += 15f
            if (y > 720f) {
                pdfDocument.finishPage(page)
                pageNumber++
                pageInfo = PdfDocument.PageInfo.Builder(595, 842, pageNumber).create()
                page = pdfDocument.startPage(pageInfo)
                canvas = page.canvas
                drawHeader(canvas)
                y = 100f
            }

            canvas.drawText(instructionsHeading, 40f, y, sectionPaint)
            y += 20f

            if (settlements.isEmpty()) {
                canvas.drawText(allSettled, 50f, y, bodyPaint)
            } else {
                for (s in settlements) {
                    if (y > 730f) {
                        pdfDocument.finishPage(page)
                        pageNumber++
                        pageInfo = PdfDocument.PageInfo.Builder(595, 842, pageNumber).create()
                        page = pdfDocument.startPage(pageInfo)
                        canvas = page.canvas
                        drawHeader(canvas)
                        y = 100f
                    }
                    val money = "$statementCurrencySymbol${LocaleFormats.fixed2(s.amount)}"
                    canvas.drawText(String.format(paymentFormat, s.from, s.to, money), 50f, y, bodyPaint)
                    y += 18f
                }
            }

            pdfDocument.finishPage(page)

            val file = File(context.cacheDir, "group_${group.id}_statement.pdf")
            FileOutputStream(file).use { out ->
                pdfDocument.writeTo(out)
            }
            pdfDocument.close()
            file
        } catch (_: Exception) {
            null
        }
    }


    /** Delegates to the canonical settlement use case so exported PDFs match
     *  the app screen (same identity mapping, frozen FX rates and currencies). */
    @Suppress("unused")
    private fun calculateGroupNetBalances(group: Group, targetCurrency: String): Map<String, Double> {
        return CalculateGroupSettlementsUseCase().calculateNetBalances(
            group = group,
            targetCurrency = targetCurrency,
            currentUserName = "You"
        )
    }
}
