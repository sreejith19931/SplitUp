package com.finance.splitup.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.finance.splitup.R
import com.finance.splitup.data.Currencies
import com.finance.splitup.data.ExpenseCategories
import com.finance.splitup.data.db.RecurringExpenseEntity
import com.finance.splitup.viewmodel.FinanceViewModel
import java.util.Locale
import com.finance.splitup.data.UiMessage
import com.finance.splitup.ui.theme.SplitUpType

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubscriptionsScreen(
    viewModel: FinanceViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val subscriptions by viewModel.recurringExpenses.collectAsState()
    var showAddDialog by remember { mutableStateOf(false) }
    var editingSubscription by remember { mutableStateOf<RecurringExpenseEntity?>(null) }
    var pendingDeleteSubscription by remember { mutableStateOf<RecurringExpenseEntity?>(null) }

    val totalMonthlyCommitment = remember(subscriptions, viewModel.defaultCurrency) {
        monthlyCommitment(subscriptions, viewModel.defaultCurrency)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.subscriptions_title), style = SplitUpType.ScreenSubtitle) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.subscriptions_back_cd))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showAddDialog = true },
                // Material3 takes an ExtendedFAB's accessibility label from the icon's
                // contentDescription, not from the text label, so it must be set here.
                icon = { Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.subscriptions_add)) },
                text = { Text(stringResource(R.string.subscriptions_add), fontWeight = FontWeight.Bold) },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = RoundedCornerShape(16.dp)
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(top = 10.dp, bottom = 80.dp)
        ) {
            // Summary Card
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    stringResource(R.string.subscriptions_monthly_commitment),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                )
                                AnimatedAmountText(
                                    targetAmount = totalMonthlyCommitment,
                                    currencySymbol = Currencies.getSymbol(viewModel.defaultCurrency),
                                    suffix = "/mo",
                                    fontSize = 24.sp,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(40.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        Icons.Rounded.Repeat,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.15f))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                stringResource(
                                    R.string.subscriptions_active_count,
                                    subscriptions.filter { !it.isIncome && it.category != ExpenseCategories.INCOME }.size
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                stringResource(R.string.subscriptions_auto_renewal),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                            )
                        }
                    }
                }
            }

            item {
                Text(stringResource(R.string.subscriptions_section), style = SplitUpType.SectionTitle, color = MaterialTheme.colorScheme.onBackground)
            }

            val expenseSubscriptions = subscriptions.filter { !it.isIncome && it.category != ExpenseCategories.INCOME }
            if (expenseSubscriptions.isEmpty()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.Subscriptions, contentDescription = null, modifier = Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
                            Text(stringResource(R.string.subscriptions_empty_title), style = SplitUpType.CardTitle)
                            Text(stringResource(R.string.subscriptions_empty_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            } else {
                items(expenseSubscriptions, key = { it.id }) { item ->
                    val loggedToast = stringResource(R.string.subscriptions_logged_toast, item.title)
                    SubscriptionCard(
                        modifier = Modifier.animateItem(),
                        item = item,
                        defaultCurrency = viewModel.defaultCurrency,
                        onClick = { editingSubscription = item },
                        onLogExpense = {
                            viewModel.markSubscriptionPaid(item)
                            UiMessage.show(loggedToast)
                        },
                        onDelete = { pendingDeleteSubscription = item }
                    )
                }
            }
        }
    }

    val updatedToastFormat = stringResource(R.string.subscriptions_updated_toast)
    val addedToastFormat = stringResource(R.string.subscriptions_added_toast)

    // R42: deleting a subscription asks first, like the other delete actions.
    val toDelete = pendingDeleteSubscription
    if (toDelete != null) {
        val removedToast = stringResource(R.string.subscriptions_removed_toast)
        AlertDialog(
            onDismissRequest = { pendingDeleteSubscription = null },
            title = { Text(stringResource(R.string.u1_delete_item_title)) },
            text = { Text(stringResource(R.string.u1_delete_item_body, toDelete.title)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteRecurringExpense(toDelete.id)
                    pendingDeleteSubscription = null
                    UiMessage.show(removedToast)
                }) {
                    Text(stringResource(R.string.u1_delete_confirm), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteSubscription = null }) {
                    Text(stringResource(R.string.u1_delete_cancel))
                }
            }
        )
    }

    if (showAddDialog || editingSubscription != null) {
        val editCurrency = editingSubscription?.currency?.ifBlank { viewModel.defaultCurrency }
            ?: viewModel.defaultCurrency
        AddSubscriptionDialog(
            existingItem = editingSubscription,
            defaultCurrency = editCurrency,
            onDismiss = { showAddDialog = false; editingSubscription = null },
            onConfirm = { title, amount, category, frequency, nextDueDate, autoAdd ->
                if (editingSubscription != null) {
                    viewModel.upsertRecurringExpense(
                        id = editingSubscription!!.id,
                        title = title,
                        amount = amount,
                        category = category,
                        frequency = frequency,
                        nextDueDate = nextDueDate,
                        currency = editingSubscription!!.currency.ifBlank { viewModel.defaultCurrency },
                        isIncome = false,
                        autoAdd = autoAdd
                    )
                    UiMessage.show(String.format(updatedToastFormat, title))
                } else {
                    viewModel.addRecurringExpense(
                        title = title,
                        amount = amount,
                        category = category,
                        frequency = frequency,
                        nextDueDate = nextDueDate,
                        currency = viewModel.defaultCurrency,
                        isIncome = false,
                        autoAdd = autoAdd
                    )
                    UiMessage.show(String.format(addedToastFormat, title))
                }
                showAddDialog = false
                editingSubscription = null
            }
        )
    }
}

@Composable
fun SubscriptionCard(
    item: RecurringExpenseEntity,
    defaultCurrency: String,
    onClick: () -> Unit,
    onLogExpense: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val symbol = Currencies.getSymbol(item.currency.ifBlank { defaultCurrency })
    Card(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(38.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Rounded.Subscriptions,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                Column {
                    Text(item.title, style = SplitUpType.CardTitle)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                text = frequencyLabel(item.frequency),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        Text(
                            stringResource(
                                R.string.subscriptions_next_due,
                                com.finance.splitup.data.DateUtils.formatDisplayDate(item.nextDueDate)
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "$symbol${com.finance.splitup.data.LocaleFormats.fixed2(item.amount)}",
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                    color = MaterialTheme.colorScheme.primary
                )

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(onClick = onLogExpense, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Rounded.AddCard, contentDescription = stringResource(R.string.subscriptions_log_cd), tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = stringResource(R.string.subscriptions_delete_cd), tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

/** The stored frequency stays English; the chip shows the device language. */
@Composable
private fun frequencyLabel(frequency: String): String = when (frequency.lowercase(Locale.ROOT)) {
    "weekly" -> stringResource(R.string.subscriptions_freq_weekly)
    "monthly" -> stringResource(R.string.subscriptions_freq_monthly)
    "yearly", "annually" -> stringResource(R.string.subscriptions_freq_yearly)
    else -> frequency
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddSubscriptionDialog(
    existingItem: RecurringExpenseEntity? = null,
    defaultCurrency: String,
    onDismiss: () -> Unit,
    onConfirm: (title: String, amount: Double, category: String, frequency: String, nextDueDate: String, autoAdd: Boolean) -> Unit
) {
    var title by remember { mutableStateOf(existingItem?.title ?: "") }
    var amountText by remember { mutableStateOf(existingItem?.amount?.let { formatInputNumber(it) } ?: "") }
    var category by remember { mutableStateOf(existingItem?.category?.ifBlank { ExpenseCategories.BILLS } ?: ExpenseCategories.BILLS) }
    var frequency by remember { mutableStateOf(existingItem?.frequency ?: "Monthly") }
    // Consent-based: auto-logging entries must be an explicit user choice,
    // never a silent default.
    var autoAdd by remember { mutableStateOf(existingItem?.autoAdd ?: false) }
    var expandedCategoryDropdown by remember { mutableStateOf(false) }

    // Express "today" as the picker's UTC-midnight millis of the LOCAL date,
    // or IST/western users get the wrong day preselected in the dialog.
    val todayMillis = remember {
        java.time.LocalDate.now().atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
    }
    val existingDueMillis = remember(existingItem) {
        existingItem?.nextDueDate?.takeIf { it.isNotBlank() }?.let { stored ->
            runCatching {
                com.finance.splitup.data.DateUtils.parseExpenseDateOrNull(stored)
                    ?.atStartOfDay(java.time.ZoneOffset.UTC)?.toInstant()?.toEpochMilli()
            }.getOrNull()
        }
    }
    var nextDueDateMillis by remember(existingItem) { mutableStateOf<Long?>(existingDueMillis ?: todayMillis) }
    var dueDateTouched by remember(existingItem) { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }

    // The value written to the database keeps one fixed form. On edit the
    // stored date is kept verbatim until the user picks a new day.
    val formattedDueDate = when {
        dueDateTouched && nextDueDateMillis != null -> {
            // Material3 DatePicker returns UTC-midnight millis — convert in UTC
            // like the canonical picker in CommonComponents, or the date shifts
            // back a day for users west of UTC.
            java.time.Instant.ofEpochMilli(nextDueDateMillis!!)
                .atZone(java.time.ZoneId.of("UTC"))
                .format(java.time.format.DateTimeFormatter.ofPattern("MMM dd, yyyy", Locale.US))
        }
        !existingItem?.nextDueDate.isNullOrBlank() -> existingItem!!.nextDueDate
        nextDueDateMillis != null -> java.time.Instant.ofEpochMilli(nextDueDateMillis!!)
            .atZone(java.time.ZoneId.of("UTC"))
            .format(java.time.format.DateTimeFormatter.ofPattern("MMM dd, yyyy", Locale.US))
        else -> ""
    }

    // The field shows the same date in the device form.
    val shownDueDate = when {
        !dueDateTouched && !existingItem?.nextDueDate.isNullOrBlank() ->
            com.finance.splitup.data.DateUtils.formatDisplayDate(existingItem!!.nextDueDate)
        nextDueDateMillis != null -> com.finance.splitup.data.LocaleFormats.mediumDate(
            java.time.Instant.ofEpochMilli(nextDueDateMillis!!)
                .atZone(java.time.ZoneId.of("UTC"))
                .toLocalDate()
        )
        else -> stringResource(R.string.subscriptions_select_due_date)
    }

    if (showDatePicker) {
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = nextDueDateMillis ?: todayMillis
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        nextDueDateMillis = datePickerState.selectedDateMillis ?: nextDueDateMillis
                        dueDateTouched = true
                        showDatePicker = false
                    }
                ) {
                    Text(stringResource(R.string.subscriptions_ok))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text(stringResource(R.string.subscriptions_cancel))
                }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existingItem != null) stringResource(R.string.subscriptions_edit_title) else stringResource(R.string.subscriptions_add), fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(stringResource(R.string.subscriptions_name_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )

                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text(stringResource(R.string.subscriptions_amount_label, Currencies.getSymbol(defaultCurrency))) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )

                // Category Dropdown
                ExposedDropdownMenuBox(
                    expanded = expandedCategoryDropdown,
                    onExpandedChange = { expandedCategoryDropdown = it }
                ) {
                    OutlinedTextField(
                        value = ExpenseCategories.getDisplayName(category),
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(stringResource(R.string.subscriptions_category_label)) },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expandedCategoryDropdown) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, true),
                        shape = RoundedCornerShape(12.dp)
                    )
                    ExposedDropdownMenu(
                        expanded = expandedCategoryDropdown,
                        onDismissRequest = { expandedCategoryDropdown = false }
                    ) {
                        ExpenseCategories.expenseCategories.forEach { cat ->
                            DropdownMenuItem(
                                text = { Text(ExpenseCategories.getDisplayName(cat)) },
                                onClick = {
                                    category = cat
                                    expandedCategoryDropdown = false
                                }
                            )
                        }
                    }
                }

                Text(stringResource(R.string.subscriptions_frequency), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("Weekly", "Monthly", "Yearly").forEach { freq ->
                        FilterChip(
                            selected = frequency == freq,
                            onClick = { frequency = freq },
                            label = { Text(frequencyLabel(freq)) }
                        )
                    }
                }

                Box(modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = shownDueDate,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(stringResource(R.string.subscriptions_next_due_label)) },
                        trailingIcon = {
                            IconButton(onClick = { showDatePicker = true }) {
                                Icon(Icons.Rounded.CalendarToday, contentDescription = stringResource(R.string.subscriptions_select_date_cd))
                            }
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    )
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .clickable { showDatePicker = true }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.subscriptions_auto_log), fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            stringResource(R.string.subscriptions_auto_log_off),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = autoAdd, onCheckedChange = { autoAdd = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val amt = amountText.parseAmount()
                    if (title.isNotBlank() && amt > 0.0) {
                        onConfirm(title, amt, category, frequency, formattedDueDate, autoAdd)
                    }
                },
                enabled = title.isNotBlank() && amountText.parseAmount() > 0.0,
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(if (existingItem != null) stringResource(R.string.subscriptions_save_changes) else stringResource(R.string.subscriptions_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.subscriptions_cancel))
            }
        }
    )
}
