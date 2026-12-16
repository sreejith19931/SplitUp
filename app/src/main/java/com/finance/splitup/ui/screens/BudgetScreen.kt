package com.finance.splitup.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import com.finance.splitup.R
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.finance.splitup.data.Currencies
import com.finance.splitup.data.Expense
import com.finance.splitup.data.ExpenseCategories
import com.finance.splitup.data.SampleData
import com.finance.splitup.ui.theme.*
import com.finance.splitup.viewmodel.FinanceViewModel
import java.util.Locale
import com.finance.splitup.ui.theme.SplitUpType

@Composable
fun BudgetScreen(
    viewModel: FinanceViewModel,
    onBack: () -> Unit
) {
    val expenses by viewModel.expenses.collectAsState()
    val budgets by viewModel.budgets.collectAsState()
    BudgetScreen(
        expenses = expenses,
        budgets = budgets,
        defaultCurrency = viewModel.defaultCurrency,
        onUpdateBudget = { category, newLimit -> viewModel.updateBudget(category, newLimit) },
        onBack = onBack
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BudgetScreen(
    expenses: List<Expense>,
    budgets: Map<String, Double>,
    defaultCurrency: String,
    onUpdateBudget: (String, Double) -> Unit,
    onBack: () -> Unit
) {
    val currencySymbol = Currencies.getSymbol(defaultCurrency)

    var editingCategory by remember { mutableStateOf<String?>(null) }
    var budgetInput by remember { mutableStateOf("") }

    val categories = remember {
        listOf(
            ExpenseCategories.FOOD,
            ExpenseCategories.TRANSPORT,
            ExpenseCategories.SHOPPING,
            ExpenseCategories.BILLS,
            ExpenseCategories.ENTERTAINMENT,
            ExpenseCategories.OTHER
        )
    }

    val spendingByCategory = remember(expenses, defaultCurrency) {
        // Budgets are monthly — compare this month's spend, not lifetime spend,
        // or the progress bars would show a user "over budget" for spending
        // that happened months ago.
        expenses.filter {
            it.amount > 0 && it.category != ExpenseCategories.INCOME &&
                com.finance.splitup.data.DateUtils.matchesDateRange(it.date, it.updatedAt, "This Month")
        }
            .groupBy { it.category }
            .mapValues { entry ->
                sumConvertedExpenses(entry.value, defaultCurrency)
            }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.budget_title), fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.budget_cd_back)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp)
        ) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(stringResource(R.string.budget_management), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f))
                        Text(
                            stringResource(R.string.budget_intro),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }

            items(categories, key = { it }) { category ->
                val spent = spendingByCategory[category] ?: 0.0
                // No limit set for this category yet: show "no budget" instead of
                // inventing a phantom 200.00 default.
                val hasBudget = budgets.containsKey(category) && (budgets[category] ?: 0.0) > 0.0
                val limit = budgets[category] ?: 0.0
                val ratio = if (limit > 0.0) (spent / limit).toFloat() else 0f
                val isExceeded = hasBudget && spent > limit
                val displayCategory = ExpenseCategories.getDisplayName(category)
                val spentText = com.finance.splitup.data.LocaleFormats.fixed2(spent)
                val limitText = com.finance.splitup.data.LocaleFormats.fixed2(limit)
                // TalkBack gets the same numbers the screen shows.
                val budgetDescription = if (hasBudget) {
                    stringResource(
                        R.string.budget_cd_with_limit,
                        displayCategory, currencySymbol, spentText, currencySymbol, limitText
                    )
                } else {
                    stringResource(R.string.budget_cd_no_limit, displayCategory, currencySymbol, spentText)
                }

                Surface(
                    modifier = Modifier
                        .animateItem()
                        .fillMaxWidth()
                        .semantics { contentDescription = budgetDescription },
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, if (isExceeded) MaterialTheme.colorScheme.error.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                val catColor = getCategoryColor(category)
                                Surface(
                                    shape = CircleShape,
                                    color = catColor.copy(alpha = 0.22f),
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(imageVector = getCategoryIcon(category), contentDescription = null, tint = catColor, modifier = Modifier.size(20.dp))
                                    }
                                }
                                Column {
                                    Text(displayCategory, style = SplitUpType.CardTitle)
                                    Text(
                                        if (hasBudget) stringResource(R.string.budget_spent_of_limit, currencySymbol, spentText, currencySymbol, limitText)
                                        else stringResource(R.string.budget_spent_no_limit, currencySymbol, spentText),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (isExceeded) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            FilledTonalButton(
                                onClick = {
                                    editingCategory = category
                                    // The shared input formatter, not a number built here.
                                    budgetInput = formatInputNumber(limit)
                                },
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text(stringResource(R.string.budget_edit_limit), style = SplitUpType.Caption, maxLines = 1, softWrap = false)
                            }
                        }

                        val animatedRatio by androidx.compose.animation.core.animateFloatAsState(
                            targetValue = ratio.coerceIn(0f, 1f),
                            animationSpec = androidx.compose.animation.core.tween(
                                durationMillis = 900,
                                delayMillis = 120,
                                easing = androidx.compose.animation.core.FastOutSlowInEasing
                            ),
                            label = "budgetFill"
                        )
                        val barColor by androidx.compose.animation.animateColorAsState(
                            targetValue = if (isExceeded) MaterialTheme.colorScheme.error else getCategoryColor(category),
                            animationSpec = androidx.compose.animation.core.tween(400),
                            label = "budgetBarColor"
                        )
                        LinearProgressIndicator(
                            progress = { animatedRatio },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp),
                            color = barColor,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant
                        )

                        val cal = java.util.Calendar.getInstance()
                        val currentDay = cal.get(java.util.Calendar.DAY_OF_MONTH)
                        val maxDays = cal.getActualMaximum(java.util.Calendar.DAY_OF_MONTH)
                        val projectedSpent = (spent / currentDay) * maxDays
                        val isProjectedExceeded = !isExceeded && limit > 0 && projectedSpent > limit && currentDay >= 3

                        if (isProjectedExceeded) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.5f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = stringResource(
                                        R.string.budget_pacing_alert,
                                        currencySymbol,
                                        com.finance.splitup.data.LocaleFormats.fixed2(projectedSpent)
                                    ),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (editingCategory != null) {
        val cat = editingCategory!!
        val parsedLimit = parseBudgetLimit(budgetInput)
        AlertDialog(
            onDismissRequest = { editingCategory = null },
            title = { Text(stringResource(R.string.budget_edit_title, ExpenseCategories.getDisplayName(cat))) },
            text = {
                OutlinedTextField(
                    value = budgetInput,
                    onValueChange = { budgetInput = filterPriceInput(it) },
                    label = { Text(stringResource(R.string.budget_monthly_limit, currencySymbol)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    isError = parsedLimit == null,
                    supportingText = if (parsedLimit == null) {
                        { Text(stringResource(R.string.u1_budget_invalid_limit)) }
                    } else null,
                    shape = RoundedCornerShape(12.dp)
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val newLimit = parseBudgetLimit(budgetInput) ?: return@Button
                        onUpdateBudget(cat, newLimit)
                        editingCategory = null
                    },
                    enabled = parsedLimit != null
                ) {
                    Text(stringResource(R.string.budget_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { editingCategory = null }) {
                    Text(stringResource(R.string.budget_cancel))
                }
            }
        )
    }
}

@Preview(showBackground = true)
@Composable
fun BudgetScreenPreview() {
    SplitUpTheme {
        BudgetScreen(
            expenses = SampleData.initialExpenses,
            budgets = SampleData.initialBudgets,
            defaultCurrency = Currencies.EUR,
            onUpdateBudget = { _, _ -> },
            onBack = {}
        )
    }
}
