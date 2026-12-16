package com.finance.splitup.ui.screens

import android.content.Intent
import android.content.res.Configuration
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.content.FileProvider
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.automirrored.rounded.CallReceived
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.finance.splitup.ui.components.EmptyStateComponent
import com.finance.splitup.ui.components.tourTarget
import com.finance.splitup.ui.components.TourHighlightArea
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import com.finance.splitup.R
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.finance.splitup.data.Currencies
import com.finance.splitup.data.Expense
import com.finance.splitup.data.ExpenseCategories
import com.finance.splitup.ui.theme.*
import com.finance.splitup.viewmodel.FinanceViewModel
import kotlinx.coroutines.launch
import java.util.Locale
import com.finance.splitup.data.UiMessage
import com.finance.splitup.ui.theme.SplitUpType

private data class PendingPersonalDelete(val kind: String, val id: String, val title: String)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PersonalExpensesScreen(
    viewModel: FinanceViewModel,
    initialCategory: String? = null,
    onNavigateToAddExpense: (expenseId: String?, isIncome: Boolean) -> Unit = { _, _ -> },
    onNavigateToEditInvestment: (String?) -> Unit = {},
    onNavigateToEditExpense: (String) -> Unit = {},
    onNavigateToGlobalSearch: () -> Unit = {},
    onNavigateToSubscriptions: () -> Unit = {},
    onNavigateToGroups: () -> Unit = {}
) {
    val context = LocalContext.current
    val expenses by viewModel.expenses.collectAsState()
    val budgets by viewModel.budgets.collectAsState()
    val incomes by viewModel.incomes.collectAsState()
    val investments by viewModel.investments.collectAsState()
    val recurringExpenses by viewModel.recurringExpenses.collectAsState()

    val isInvestmentRequest = initialCategory?.equals("INVESTMENT", ignoreCase = true) == true || initialCategory?.equals("Investments", ignoreCase = true) == true
    val isIncomeRequest = initialCategory?.equals("INCOME", ignoreCase = true) == true || initialCategory?.equals(ExpenseCategories.INCOME, ignoreCase = true) == true
    var selectedCategoryFilter by remember { mutableStateOf<String?>(if (isIncomeRequest || isInvestmentRequest) null else initialCategory) }
    var selectedDateRange by remember { mutableStateOf("All") }
    var selectedPersonalTab by remember { mutableIntStateOf(if (isInvestmentRequest) 2 else if (isIncomeRequest) 1 else 0) } // 0 = Expenses, 1 = Incomes, 2 = Investments

    LaunchedEffect(initialCategory) {
        if (initialCategory?.equals("INVESTMENT", ignoreCase = true) == true || initialCategory?.equals("Investments", ignoreCase = true) == true) {
            selectedPersonalTab = 2
            selectedCategoryFilter = null
        } else if (initialCategory?.equals("INCOME", ignoreCase = true) == true || initialCategory?.equals(ExpenseCategories.INCOME, ignoreCase = true) == true) {
            selectedPersonalTab = 1
            selectedCategoryFilter = null
        } else if (initialCategory != null) {
            selectedCategoryFilter = initialCategory
        }
    }

    var showBudgetsDialog by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var pendingPersonalDelete by remember { mutableStateOf<PendingPersonalDelete?>(null) }

    val filteredExpenses = remember(expenses, selectedCategoryFilter, selectedDateRange) {
        expenses.filter { exp ->
            exp.category != ExpenseCategories.INCOME &&
            (selectedCategoryFilter == null || exp.category == selectedCategoryFilter) &&
            com.finance.splitup.data.DateUtils.matchesDateRange(exp.date, exp.updatedAt, selectedDateRange)
        }.sortedByDescending { com.finance.splitup.data.DateUtils.parseExpenseDate(it.date, it.updatedAt) }
    }

    val totalPersonalSpent = remember(filteredExpenses, viewModel.defaultCurrency) {
        sumConvertedExpenses(
            filteredExpenses.filter { exp -> exp.category != ExpenseCategories.INCOME },
            viewModel.defaultCurrency
        )
    }
    val currencySymbol = Currencies.getSymbol(viewModel.defaultCurrency)
    val recurringIncomes = recurringExpenses.filter { it.isIncome || it.category == ExpenseCategories.INCOME }
    // QA #14: in landscape the summary card squeezed the list off screen; drop it there.
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val groups by viewModel.groups.collectAsState()

    // The stored range keys stay English (the date filter reads them); the chip
    // and the header show the device language.
    val allRangeLabel = stringResource(R.string.expenses_range_all)
    val thisMonthRangeLabel = stringResource(R.string.expenses_range_this_month)
    val last30RangeLabel = stringResource(R.string.expenses_range_last_30)
    val thisYearRangeLabel = stringResource(R.string.expenses_range_this_year)
    fun rangeLabel(range: String): String = when (range) {
        "This Month" -> thisMonthRangeLabel
        "Last 30 Days" -> last30RangeLabel
        "This Year" -> thisYearRangeLabel
        else -> allRangeLabel
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.expenses_title), style = SplitUpType.ScreenSubtitle) },
                actions = {
                    // Text read at composition, so a language change updates it.
                    val pdfReadyTitle = stringResource(R.string.expenses_pdf_ready_title)
                    val pdfReadyBody = stringResource(R.string.expenses_pdf_ready_body)
                    val pdfSubject = stringResource(R.string.expenses_pdf_subject)
                    val pdfChooser = stringResource(R.string.expenses_pdf_chooser)
                    val pdfFailed = stringResource(R.string.expenses_pdf_failed)
                    val exportErrorFormat = stringResource(R.string.expenses_export_error)
                    val csvSubject = stringResource(R.string.expenses_csv_subject)
                    val csvChooser = stringResource(R.string.expenses_csv_chooser)
                    val csvErrorFormat = stringResource(R.string.expenses_csv_error)
                    val invCsvSubject = stringResource(R.string.expenses_inv_csv_subject)
                    val invCsvChooser = stringResource(R.string.expenses_inv_csv_chooser)
                    // Budgets Button on Top Right
                    IconButton(onClick = { showBudgetsDialog = true }) {
                        Icon(
                            Icons.Rounded.AccountBalanceWallet,
                            contentDescription = stringResource(R.string.expenses_cd_manage_budgets),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    IconButton(onClick = onNavigateToGlobalSearch) {
                        Icon(
                            Icons.Rounded.Search,
                            contentDescription = stringResource(R.string.expenses_cd_search),
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Box {
                        IconButton(onClick = { showMenu = true }) {
                            Icon(
                                Icons.Rounded.MoreVert,
                                contentDescription = stringResource(R.string.expenses_cd_more),
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        DropdownMenu(
                            expanded = showMenu,
                            onDismissRequest = { showMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.expenses_menu_export_pdf)) },
                                onClick = {
                                    showMenu = false
                                    try {
                                        val pdfFile = com.finance.splitup.data.PdfGenerator.generateFullAppSummaryPdf(context, expenses, groups, investments)
                                        if (pdfFile != null) {
                                            viewModel.postSystemNotification(
                                                pdfReadyTitle,
                                                pdfReadyBody,
                                                FinanceViewModel.CHANNEL_EXPORTS_INSIGHTS
                                            )
                                            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", pdfFile)
                                            val intent = Intent(Intent.ACTION_SEND).apply {
                                                type = "application/pdf"
                                                putExtra(Intent.EXTRA_SUBJECT, pdfSubject)
                                                putExtra(Intent.EXTRA_STREAM, uri)
                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            }
                                            context.startActivity(Intent.createChooser(intent, pdfChooser))
                                        } else {
                                            UiMessage.show(pdfFailed)
                                        }
                                    } catch (e: Exception) {
                                        UiMessage.show(String.format(exportErrorFormat, e.localizedMessage ?: ""))
                                    }
                                },
                                leadingIcon = { Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, tint = MaterialTheme.colorScheme.primary) }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.expenses_menu_export_csv)) },
                                onClick = {
                                    showMenu = false
                                    try {
                                        val csvFile = com.finance.splitup.data.CsvExportImporter.exportExpensesToCsv(context, expenses)
                                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", csvFile)
                                        val intent = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/csv"
                                            putExtra(Intent.EXTRA_SUBJECT, csvSubject)
                                            putExtra(Intent.EXTRA_STREAM, uri)
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(Intent.createChooser(intent, csvChooser))
                                    } catch (e: Exception) {
                                        UiMessage.show(String.format(csvErrorFormat, e.localizedMessage ?: ""))
                                    }
                                },
                                leadingIcon = { Icon(Icons.Rounded.TableChart, contentDescription = null, tint = MaterialTheme.colorScheme.primary) }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.expenses_menu_export_inv_csv)) },
                                onClick = {
                                    showMenu = false
                                    try {
                                        val csvFile = com.finance.splitup.data.CsvExportImporter.exportInvestmentsToCsv(context, investments)
                                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", csvFile)
                                        val intent = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/csv"
                                            putExtra(Intent.EXTRA_SUBJECT, invCsvSubject)
                                            putExtra(Intent.EXTRA_STREAM, uri)
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(Intent.createChooser(intent, invCsvChooser))
                                    } catch (e: Exception) {
                                        UiMessage.show(String.format(csvErrorFormat, e.localizedMessage ?: ""))
                                    }
                                },
                                leadingIcon = { Icon(Icons.Rounded.TrendingUp, contentDescription = null, tint = MaterialTheme.colorScheme.primary) }
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { onNavigateToAddExpense(null, selectedPersonalTab == 1) },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = RoundedCornerShape(16.dp)
            ) {
                Icon(
                    Icons.Rounded.Add,
                    contentDescription = if (selectedPersonalTab == 1) stringResource(R.string.expenses_cd_add_income)
                    else stringResource(R.string.expenses_cd_add_expense)
                )
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 10.dp, vertical = 2.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            contentPadding = PaddingValues(bottom = 110.dp) // keep the last card clear of the FAB (#15)
        ) {
            // QA #12: the summary is an expense figure, so it belongs to the Expenses tab only.
            item {
                if (selectedPersonalTab == 0 && !isLandscape) {
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val isWide = maxWidth >= 700.dp
                    if (isWide) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Card(
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(20.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                                elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp)
                                ) {
                                    Text(
                                        if (selectedDateRange == "All") stringResource(R.string.expenses_total_spent)
                                        else stringResource(R.string.expenses_total_spent_range, rangeLabel(selectedDateRange)),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                    )
                                    AnimatedAmountText(
                                        targetAmount = totalPersonalSpent,
                                        currencySymbol = currencySymbol,
                                        fontSize = 28.sp,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    val subtitleText = if (selectedCategoryFilter != null) {
                                        stringResource(
                                            R.string.expenses_filtered_by,
                                            ExpenseCategories.getDisplayName(selectedCategoryFilter!!)
                                        )
                                    } else if (selectedDateRange != "All") {
                                        stringResource(R.string.expenses_range, rangeLabel(selectedDateRange))
                                    } else {
                                        stringResource(R.string.expenses_logged_subtitle)
                                    }
                                    Text(subtitleText, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f))
                                }
                            }
                            Card(
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(20.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                                elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp)
                                ) {
                                    Text(stringResource(R.string.expenses_total_incomes), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f))
                                    val totalIncome = sumConvertedAmounts(
                                        incomes.map { it.amount to it.currency },
                                        viewModel.defaultCurrency
                                    )
                                    AnimatedAmountText(
                                        targetAmount = totalIncome,
                                        currencySymbol = currencySymbol,
                                        fontSize = 28.sp,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(stringResource(R.string.expenses_incomes_subtitle), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.7f))
                                }
                            }
                        }
                    } else {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                            elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp)
                            ) {
                                Text(if (selectedDateRange == "All") "Total Personal Spent" else "Total Personal Spent · $selectedDateRange", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f))
                                AnimatedAmountText(
                                    targetAmount = totalPersonalSpent,
                                    currencySymbol = currencySymbol,
                                    fontSize = 28.sp,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                val subtitleText = if (selectedCategoryFilter != null) {
                                    stringResource(
                                        R.string.expenses_filtered_by,
                                        ExpenseCategories.getDisplayName(selectedCategoryFilter!!)
                                    )
                                } else if (selectedDateRange != "All") {
                                    stringResource(R.string.expenses_range, rangeLabel(selectedDateRange))
                                } else {
                                    stringResource(R.string.expenses_logged_subtitle)
                                }
                                Text(subtitleText, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f))
                            }
                        }
                    }
                }
                }
            }

            item {
                SingleChoiceSegmentedButtonRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                ) {
                    SegmentedButton(
                        selected = selectedPersonalTab == 0,
                        onClick = { selectedPersonalTab = 0 },
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 3),
                        icon = {},
                        colors = SegmentedButtonDefaults.colors(
                            activeContainerColor = MaterialTheme.colorScheme.primary,
                            activeContentColor = MaterialTheme.colorScheme.onPrimary,
                            inactiveContainerColor = MaterialTheme.colorScheme.surface,
                            inactiveContentColor = MaterialTheme.colorScheme.onSurface
                        )
                    ) {
                        Text(text = stringResource(R.string.expenses_tab_expenses), maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, style = SplitUpType.ChipLabelMedium)
                    }
                    SegmentedButton(
                        selected = selectedPersonalTab == 1,
                        onClick = { selectedPersonalTab = 1 },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 3),
                        icon = {},
                        colors = SegmentedButtonDefaults.colors(
                            activeContainerColor = MaterialTheme.colorScheme.primary,
                            activeContentColor = MaterialTheme.colorScheme.onPrimary,
                            inactiveContainerColor = MaterialTheme.colorScheme.surface,
                            inactiveContentColor = MaterialTheme.colorScheme.onSurface
                        )
                    ) {
                        Text(text = stringResource(R.string.expenses_tab_incomes), maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, style = SplitUpType.ChipLabelMedium)
                    }
                    SegmentedButton(
                        selected = selectedPersonalTab == 2,
                        onClick = { selectedPersonalTab = 2 },
                        shape = SegmentedButtonDefaults.itemShape(index = 2, count = 3),
                        icon = {},
                        colors = SegmentedButtonDefaults.colors(
                            activeContainerColor = MaterialTheme.colorScheme.primary,
                            activeContentColor = MaterialTheme.colorScheme.onPrimary,
                            inactiveContainerColor = MaterialTheme.colorScheme.surface,
                            inactiveContentColor = MaterialTheme.colorScheme.onSurface
                        )
                    ) {
                        Text(text = stringResource(R.string.expenses_tab_investments), maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, style = SplitUpType.ChipLabelMedium)
                    }
                }
            }

            if (selectedPersonalTab == 1) {
                // INCOMES TAB
                item {
                    val totalIncomeAmt = remember(incomes, recurringExpenses, viewModel.defaultCurrency) {
                        val rows = incomes.map { it.amount to it.currency } +
                            recurringExpenses.filter { it.isIncome || it.category == ExpenseCategories.INCOME }
                                .map { it.amount to it.currency }
                        sumConvertedAmounts(rows, viewModel.defaultCurrency)
                    }

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(stringResource(R.string.expenses_total_recorded_income), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                "+$currencySymbol${com.finance.splitup.data.LocaleFormats.fixed2(totalIncomeAmt)}",
                                fontWeight = FontWeight.Bold,
                                color = EmeraldSuccess,
                                fontSize = 24.sp
                            )
                        }
                    }
                }

                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.expenses_one_time_incomes, incomes.size),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = { onNavigateToAddExpense(null, true) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.expenses_action_add_income), maxLines = 1, softWrap = false)
                        }
                    }
                }

                if (incomes.isEmpty() && recurringIncomes.isEmpty()) {
                    item {
                        EmptyStateComponent(
                            icon = Icons.AutoMirrored.Rounded.CallReceived,
                            title = stringResource(R.string.expenses_empty_income_title),
                            description = stringResource(R.string.expenses_empty_income_desc),
                            primaryActionText = stringResource(R.string.expenses_action_add_income),
                            onPrimaryAction = { onNavigateToAddExpense(null, true) }
                        )
                    }
                } else if (incomes.isEmpty()) {
                    // QA #13: recurring income is already counted in the total and listed below.
                    item {
                        Text(
                            stringResource(R.string.expenses_no_one_time_incomes),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp)
                        )
                    }
                } else {
                    items(incomes, key = { it.id }) { income ->
                        Card(
                            modifier = Modifier
                                .animateItem()
                                .fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(16.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Surface(
                                        shape = CircleShape,
                                        color = EmeraldSuccess.copy(alpha = 0.15f),
                                        modifier = Modifier.size(40.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(Icons.Rounded.AttachMoney, contentDescription = null, tint = EmeraldSuccess, modifier = Modifier.size(20.dp))
                                        }
                                    }
                                    Column {
                                        Text(income.title, style = SplitUpType.RowTitle, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                        Text("${income.source} • ${com.finance.splitup.data.DateUtils.formatDisplayDate(income.date, income.updatedAt)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(text = "+${Currencies.getSymbol(income.currency)}${com.finance.splitup.data.LocaleFormats.fixed2(income.amount)}", style = SplitUpType.CardTitle, color = EmeraldSuccess)
                                    IconButton(onClick = { pendingPersonalDelete = PendingPersonalDelete("income", income.id, income.title) }) {
                                        Icon(
                                            Icons.Rounded.DeleteOutline,
                                            contentDescription = stringResource(R.string.expenses_cd_delete_income),
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.expenses_recurring_incomes),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = { onNavigateToAddExpense(null, true) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.expenses_action_add_recurring_income), maxLines = 1, softWrap = false)
                        }
                    }
                }

                if (recurringIncomes.isEmpty()) {
                    item {
                        EmptyStateComponent(
                            icon = Icons.Rounded.Repeat,
                            title = stringResource(R.string.expenses_empty_recurring_title),
                            description = stringResource(R.string.expenses_empty_recurring_desc)
                        )
                    }
                } else {
                    items(recurringIncomes, key = { it.id }) { recInc ->
                        Card(
                            modifier = Modifier
                                .animateItem()
                                .fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(16.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Surface(
                                        shape = CircleShape,
                                        color = EmeraldSuccess.copy(alpha = 0.15f),
                                        modifier = Modifier.size(40.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(Icons.Rounded.Repeat, contentDescription = null, tint = EmeraldSuccess, modifier = Modifier.size(20.dp))
                                        }
                                    }
                                    Column {
                                        Text(recInc.title, style = SplitUpType.RowTitle, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                        Text(
                                            stringResource(
                                                R.string.expenses_frequency_next,
                                                localizedFrequencyLabel(recInc.frequency),
                                                com.finance.splitup.data.DateUtils.formatDisplayDate(recInc.nextDueDate, recInc.updatedAt)
                                            ),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(text = "+${Currencies.getSymbol(recInc.currency)}${com.finance.splitup.data.LocaleFormats.fixed2(recInc.amount)}", style = SplitUpType.CardTitle, color = EmeraldSuccess)
                                    IconButton(onClick = { pendingPersonalDelete = PendingPersonalDelete("recurring", recInc.id, recInc.title) }) {
                                        Icon(
                                            Icons.Rounded.DeleteOutline,
                                            contentDescription = stringResource(R.string.expenses_cd_delete_recurring_income),
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (selectedPersonalTab == 2) {
                // INVESTMENTS TAB
                item {
                    val totalInvestmentAmt = remember(investments, viewModel.defaultCurrency) {
                        sumInvestments(investments, viewModel.defaultCurrency)
                    }

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(stringResource(R.string.expenses_total_investments), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                "$currencySymbol${com.finance.splitup.data.LocaleFormats.fixed2(totalInvestmentAmt)}",
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                fontSize = 24.sp
                            )
                        }
                    }
                }

                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.expenses_portfolio_investments, investments.size),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = { onNavigateToEditInvestment(null) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.expenses_action_add_investment), maxLines = 1, softWrap = false)
                        }
                    }
                }

                if (investments.isEmpty()) {
                    item {
                        EmptyStateComponent(
                            icon = Icons.Rounded.TrendingUp,
                            title = stringResource(R.string.expenses_empty_investments_title),
                            description = stringResource(R.string.expenses_empty_investments_desc),
                            primaryActionText = stringResource(R.string.expenses_action_add_investment),
                            onPrimaryAction = { onNavigateToEditInvestment(null) }
                        )
                    }
                } else {
                    items(investments, key = { it.id }) { inv ->
                        Card(
                            modifier = Modifier
                                .animateItem()
                                .fillMaxWidth()
                                .clickable { onNavigateToEditInvestment(inv.id) },
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        modifier = Modifier.size(44.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                com.finance.splitup.data.InvestmentCategories.getEmoji(inv.category),
                                                fontSize = 20.sp
                                            )
                                        }
                                    }
                                    Column {
                                        Text(inv.title, style = SplitUpType.CardTitle)
                                        val subtitle = com.finance.splitup.data.InvestmentCategories.getDisplayName(inv.category) + (if (inv.brokerOrPlatform.isNotBlank()) " • ${inv.brokerOrPlatform}" else "")
                                        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(text = "${Currencies.getSymbol(inv.currency)}${com.finance.splitup.data.LocaleFormats.fixed2(inv.amount)}", style = SplitUpType.CardTitle, color = MaterialTheme.colorScheme.primary)
                                    IconButton(onClick = { pendingPersonalDelete = PendingPersonalDelete("investment", inv.id, inv.title) }) {
                                        Icon(
                                            Icons.Rounded.DeleteOutline,
                                            contentDescription = stringResource(R.string.expenses_cd_delete_investment),
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (selectedPersonalTab == 0) {
                // EXPENSES & RECURRING (Combined Section)

                // 1. Filters at the top
                item {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.tourTarget(TourHighlightArea.TOP_SEARCH_FILTERS)
                    ) {
                        // The stored keys stay English; the chips show the device language.
                        val ranges = listOf("All", "This Month", "Last 30 Days", "This Year")
                        items(ranges, key = { it }) { range ->
                            FilterChip(
                                selected = selectedDateRange == range,
                                onClick = { selectedDateRange = range },
                                label = { Text(rangeLabel(range), style = SplitUpType.Caption) },
                                shape = RoundedCornerShape(10.dp)
                            )
                        }
                    }
                }

                item {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        item {
                            FilterChip(
                                selected = selectedCategoryFilter == null,
                                onClick = { selectedCategoryFilter = null },
                                label = { Text(stringResource(R.string.expenses_range_all)) },
                                shape = RoundedCornerShape(10.dp)
                            )
                        }
                        items(ExpenseCategories.expenseCategories, key = { it }) { category ->
                            FilterChip(
                                selected = selectedCategoryFilter == category,
                                onClick = {
                                    selectedCategoryFilter = if (selectedCategoryFilter == category) null else category
                                },
                                label = { Text(ExpenseCategories.getDisplayName(category)) },
                                shape = RoundedCornerShape(10.dp)
                            )
                        }
                    }
                }

                // 2. Recurring Bills & Subscriptions Summary Card (Links to Subscriptions Hub)
                item {
                    Spacer(modifier = Modifier.height(4.dp))
                    val recurringSubs = recurringExpenses.filter { !it.isIncome && it.category != ExpenseCategories.INCOME }
                    val totalSubsAmt = sumConvertedAmounts(
                        recurringSubs.map { it.amount to it.currency },
                        viewModel.defaultCurrency
                    )

                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onNavigateToSubscriptions),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.2f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    modifier = Modifier.size(44.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(Icons.Rounded.Subscriptions, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
                                    }
                                }
                                Column {
                                    Text(stringResource(R.string.expenses_recurring_bills_title), style = SplitUpType.RowTitle)
                                    Text(
                                        stringResource(
                                            R.string.expenses_recurring_bills_subtitle,
                                            recurringSubs.size,
                                            currencySymbol,
                                            com.finance.splitup.data.LocaleFormats.fixed2(totalSubsAmt)
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Icon(
                                Icons.Rounded.ChevronRight,
                                contentDescription = stringResource(R.string.expenses_cd_open_subscriptions),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                item {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(stringResource(R.string.expenses_one_time_expenses), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                }

                if (filteredExpenses.isEmpty()) {
                    item {
                        EmptyStateComponent(
                            icon = Icons.AutoMirrored.Rounded.ReceiptLong,
                            title = if (selectedCategoryFilter != null) {
                                stringResource(
                                    R.string.expenses_empty_filtered_title,
                                    ExpenseCategories.getDisplayName(selectedCategoryFilter!!)
                                )
                            } else stringResource(R.string.expenses_empty_expenses_title),
                            description = if (selectedCategoryFilter != null) stringResource(R.string.expenses_empty_filtered_desc)
                            else stringResource(R.string.expenses_empty_expenses_desc),
                            primaryActionText = stringResource(R.string.expenses_action_add_expense),
                            onPrimaryAction = { onNavigateToAddExpense(null, false) }
                        )
                    }
                } else {
                    val groupedPersonalExpenses = filteredExpenses.groupBy {
                        com.finance.splitup.data.DateUtils.formatDisplayDate(it.date, it.updatedAt)
                    }.entries.toList()

                    groupedPersonalExpenses.forEach { (date, dateExpenses) ->
                        stickyHeader(key = date) {
                            val dayTotal = sumConvertedExpenses(
                                dateExpenses.filter { it.category != ExpenseCategories.INCOME },
                                viewModel.defaultCurrency
                            )
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                color = MaterialTheme.colorScheme.background.copy(alpha = 0.95f)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 4.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = date,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = stringResource(
                                            R.string.expenses_day_total,
                                            currencySymbol,
                                            com.finance.splitup.data.LocaleFormats.fixed2(dayTotal)
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        items(dateExpenses, key = { it.id }) { expense ->
                            val deletedFormat = stringResource(R.string.expenses_deleted_toast)
                            val undoLabel = stringResource(R.string.expenses_undo)
                            ExpenseItemCard(
                                modifier = Modifier.animateItem(),
                                expense = expense,
                                viewModel = viewModel,
                                onDelete = {
                                    viewModel.deleteExpense(expense.id)
                                    scope.launch {
                                        val result = snackbarHostState.showSnackbar(
                                            message = String.format(deletedFormat, expense.title),
                                            actionLabel = undoLabel,
                                            duration = SnackbarDuration.Short
                                        )
                                        if (result == SnackbarResult.ActionPerformed) {
                                            viewModel.updateExpense(expense)
                                        }
                                    }
                                },
                                onEdit = { onNavigateToEditExpense(expense.id) }
                            )
                        }
                    }
                }
            }
        }
    }

    // Budgets Modal Bottom Sheet / Dialog
    if (showBudgetsDialog) {
        AlertDialog(
            onDismissRequest = { showBudgetsDialog = false },
            title = { Text(stringResource(R.string.expenses_budgets_title), fontWeight = FontWeight.Bold) },
            text = {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 450.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        var totalMonthlyInput by remember(budgets) { mutableStateOf(formatInputNumber(budgets.values.sum())) }
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(stringResource(R.string.expenses_budget_allocation), style = SplitUpType.RowTitle)
                            OutlinedTextField(
                                value = totalMonthlyInput,
                                onValueChange = { totalMonthlyInput = it },
                                label = { Text(stringResource(R.string.expenses_total_monthly_budget, currencySymbol)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                            )
                            val distributedMessage = stringResource(R.string.expenses_budgets_distributed)
                            Button(
                                onClick = {
                                    val total = totalMonthlyInput.parseAmount()
                                    if (total > 0.0) {
                                        val cats = ExpenseCategories.expenseCategories
                                        val perCat = kotlin.math.round((total / cats.size) * 100) / 100.0
                                        cats.forEachIndexed { index, cat ->
                                            val amountToAssign = if (index == cats.size - 1) {
                                                val runningSum = perCat * (cats.size - 1)
                                                kotlin.math.round((total - runningSum) * 100) / 100.0
                                            } else {
                                                perCat
                                            }
                                            viewModel.updateBudget(cat, amountToAssign)
                                        }
                                        scope.launch {
                                            snackbarHostState.showSnackbar(distributedMessage)
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(stringResource(R.string.expenses_auto_distribute))
                            }
                        }
                    }

                    item {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(stringResource(R.string.expenses_category_limits), style = SplitUpType.RowTitle)
                    }

                    items(ExpenseCategories.expenseCategories, key = { it }) { category ->
                        // Prefill empty for unset budgets — showing a phantom
                        // 200 makes users believe a limit already exists.
                        val currentLimit = budgets[category] ?: 0.0
                        var limitText by remember(category) { mutableStateOf(currentLimit.takeIf { it > 0 }?.let { formatInputNumber(it) } ?: "") }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(text = ExpenseCategories.getDisplayName(category), style = SplitUpType.ItemTitleMedium, modifier = Modifier.weight(1f))
                            OutlinedTextField(
                                value = limitText,
                                onValueChange = { newVal ->
                                    limitText = newVal
                                    newVal.parseAmount().let { limit ->
                                        viewModel.updateBudget(category, limit)
                                    }
                                },
                                modifier = Modifier.width(110.dp),
                                shape = RoundedCornerShape(12.dp),
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = { showBudgetsDialog = false }) {
                    Text(stringResource(R.string.expenses_done))
                }
            }
        )
    }

    val deleteTarget = pendingPersonalDelete
    if (deleteTarget != null) {
        AlertDialog(
            onDismissRequest = { pendingPersonalDelete = null },
            title = { Text(stringResource(R.string.u1_delete_item_title), fontWeight = FontWeight.Bold) },
            text = { Text(stringResource(R.string.u1_delete_item_body, deleteTarget.title)) },
            confirmButton = {
                Button(
                    onClick = {
                        when (deleteTarget.kind) {
                            "income" -> viewModel.deleteIncome(deleteTarget.id)
                            "recurring" -> viewModel.deleteRecurringExpense(deleteTarget.id)
                            "investment" -> viewModel.deleteInvestment(deleteTarget.id)
                        }
                        pendingPersonalDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError)
                ) {
                    Text(stringResource(R.string.u1_delete_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingPersonalDelete = null }) {
                    Text(stringResource(R.string.u1_delete_cancel))
                }
            }
        )
    }
}
}

@Composable
private fun localizedFrequencyLabel(frequency: String): String = when (frequency.lowercase(Locale.ROOT)) {
    "weekly" -> stringResource(R.string.expense_freq_weekly)
    "yearly", "annually" -> stringResource(R.string.expense_freq_yearly)
    else -> stringResource(R.string.expense_freq_monthly)
}
