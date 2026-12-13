package com.finance.splitup.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.finance.splitup.R
import com.finance.splitup.data.Currencies
import com.finance.splitup.data.ExpenseCategories
import com.finance.splitup.viewmodel.FinanceViewModel
import java.util.Locale
import com.finance.splitup.ui.theme.SplitUpType

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReceiptAllocationScreen(
    viewModel: FinanceViewModel,
    onBack: () -> Unit,
    onExpenseAdded: () -> Unit
) {
    val scannedReceipt = viewModel.currentExtractedReceipt
    val groups = viewModel.groups.collectAsState().value

    if (scannedReceipt == null) {
        // No receipt scanned (process death / deep-link). Never fabricate one.
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(Icons.Rounded.DocumentScanner, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(56.dp))
            Spacer(modifier = Modifier.height(12.dp))
            Text(stringResource(R.string.receipt_allocation_no_receipt), style = SplitUpType.CardTitle)
            Text(
                stringResource(R.string.receipt_allocation_no_receipt_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(16.dp))
            Button(onClick = onBack, shape = RoundedCornerShape(16.dp)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.receipt_allocation_back))
            }
        }
        return
    }
    val extracted = scannedReceipt
    val currencySymbol = Currencies.getSymbol(extracted.currency)

    var isPersonalExpense by remember { mutableStateOf(false) }
    var selectedCategory by remember { mutableStateOf(ExpenseCategories.FOOD) }

    var selectedGroup by remember {
        mutableStateOf(
            groups.firstOrNull { it.id == viewModel.targetGroupIdForReceipt } ?: groups.firstOrNull()
        )
    }

    var selectedPayer by remember { mutableStateOf("You") }
    var expenseDate by remember(extracted) { mutableStateOf(extracted.date.ifBlank { "Today" }) }
    var splitModeEqual by remember { mutableStateOf(true) }
    // The calculator card is long; keep it collapsed unless the user wants it.
    var calculatorExpanded by remember { mutableStateOf(false) }
    var tipPercentText by remember { mutableStateOf("") }
    var tipPercent by remember { mutableStateOf(0) }
    var tipAmountText by remember { mutableStateOf("") }
    var discountPercentText by remember { mutableStateOf("") }
    var discountPercent by remember { mutableStateOf(0) }
    var discountAmountText by remember { mutableStateOf("") }
    var taxPercentText by remember { mutableStateOf("") }
    var taxPercent by remember { mutableStateOf(0) }
    // Base for discount/tax/tip math must be the PRE-tax subtotal. Using the
    // grand total here double-counted: entering the receipt's own tax row on
    // top of a tax-inclusive grand total produced "total + tax" payables.
    // The receipt's tax line is prefilled below so subtotal + tax reconciles
    // to the same grand total with honest itemization.
    var extraTaxAmount by remember { mutableStateOf("") }
    val hasUsableSubtotal = extracted.subtotal > 0.0 && extracted.taxAmount <= extracted.subtotal
    val baseAmount = if (hasUsableSubtotal) extracted.subtotal
    else (extracted.totalAmount - extracted.taxAmount - extracted.tipAmount).coerceAtLeast(0.0)
    if (hasUsableSubtotal && extracted.taxAmount > 0.0) {
        LaunchedEffect(extracted.date, extracted.totalAmount) {
            if (extraTaxAmount.isBlank()) extraTaxAmount = formatInputNumber(extracted.taxAmount)
        }
    }
    val flatTaxValue = extraTaxAmount.parseAmount()
    val flatDiscountVal = discountAmountText.parseAmount()
    val flatTipVal = tipAmountText.parseAmount()
    val percentDiscountVal = baseAmount * (discountPercent / 100.0)
    val totalDiscount = flatDiscountVal + percentDiscountVal
    val discountedBase = kotlin.math.max(0.0, baseAmount - totalDiscount)
    val percentTaxVal = discountedBase * (taxPercent / 100.0)
    val totalTax = flatTaxValue + percentTaxVal
    val percentTipVal = discountedBase * (tipPercent / 100.0)
    val totalTip = flatTipVal + percentTipVal
    val calculatedTotal = kotlin.math.round((discountedBase + totalTip + totalTax) * 100) / 100.0

    var itemAssignments by remember {
        mutableStateOf(
            extracted.lineItems.associate { item ->
                item.id to (selectedGroup?.members ?: listOf("You"))
            }
        )
    }

    LaunchedEffect(selectedGroup) {
        selectedGroup?.let { group ->
            itemAssignments = extracted.lineItems.associate { item ->
                item.id to group.members
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.receipt_allocation_title), style = SplitUpType.ScreenSubtitle) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.receipt_allocation_back)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
            ) {
                Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(text = extracted.merchantName, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    if (extracted.subtotal > 0.0) {
                        Text(text = stringResource(R.string.receipt_allocation_netto, "$currencySymbol${com.finance.splitup.data.LocaleFormats.fixed2(extracted.subtotal)}"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f))
                        Text(text = stringResource(R.string.receipt_allocation_included_tax, "$currencySymbol${com.finance.splitup.data.LocaleFormats.fixed2(extracted.taxAmount)}"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f))
                    }
                    Text(
                        text = if (extracted.subtotal > 0.0) {
                            stringResource(R.string.receipt_allocation_brutto, "$currencySymbol${com.finance.splitup.data.LocaleFormats.fixed2(extracted.totalAmount)}")
                        } else {
                            stringResource(R.string.receipt_allocation_base_total, "$currencySymbol${com.finance.splitup.data.LocaleFormats.fixed2(extracted.totalAmount)}")
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                    )
                    if (totalDiscount > 0.0) {
                        Text(text = stringResource(R.string.receipt_allocation_discount, "$currencySymbol${com.finance.splitup.data.LocaleFormats.fixed2(totalDiscount)}"), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                    if (totalTax > 0.0) {
                        Text(text = stringResource(R.string.receipt_allocation_tax, "$currencySymbol${com.finance.splitup.data.LocaleFormats.fixed2(totalTax)}"), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                    if (totalTip > 0.0) {
                        Text(text = stringResource(R.string.receipt_allocation_tip, "$currencySymbol${com.finance.splitup.data.LocaleFormats.fixed2(totalTip)}"), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                    Text(
                        text = if (extracted.subtotal > 0.0) {
                            stringResource(R.string.receipt_allocation_to_split, "$currencySymbol${com.finance.splitup.data.LocaleFormats.fixed2(calculatedTotal)}")
                        } else {
                            stringResource(R.string.receipt_allocation_final_total, "$currencySymbol${com.finance.splitup.data.LocaleFormats.fixed2(calculatedTotal)}")
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }

            // Expense Type Selector (Personal vs Group)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(stringResource(R.string.receipt_allocation_expense_type), style = SplitUpType.SectionTitle)
                SingleChoiceSegmentedButtonRow {
                    SegmentedButton(
                        selected = isPersonalExpense,
                        onClick = { isPersonalExpense = true },
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
                    ) {
                        Text(stringResource(R.string.receipt_allocation_personal))
                    }
                    SegmentedButton(
                        selected = !isPersonalExpense,
                        onClick = { isPersonalExpense = false },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
                    ) {
                        Text(stringResource(R.string.receipt_allocation_group))
                    }
                }
            }

            // Tip, Tax & Discount Calculator Card
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(stringResource(R.string.receipt_allocation_calculator), style = SplitUpType.RowTitle, modifier = Modifier.weight(1f))
                        IconButton(onClick = { calculatorExpanded = !calculatorExpanded }, modifier = Modifier.size(32.dp)) {
                            Icon(
                                if (calculatorExpanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                                contentDescription = if (calculatorExpanded) {
                                    stringResource(R.string.receipt_allocation_collapse)
                                } else {
                                    stringResource(R.string.receipt_allocation_expand)
                                }
                            )
                        }
                    }
                    if (calculatorExpanded) {

                    Text(stringResource(R.string.receipt_allocation_tip_label), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(0, 10, 15, 20).forEach { pct ->
                            FilterChip(
                                selected = tipPercent == pct,
                                onClick = {
                                    tipPercent = pct
                                    tipPercentText = if (pct > 0) pct.toString() else ""
                                },
                                label = { Text(stringResource(R.string.receipt_allocation_tip_chip, pct)) },
                                shape = RoundedCornerShape(10.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = tipPercentText,
                            onValueChange = { input ->
                                val clean = input.filter { it.isDigit() }
                                if (clean.length <= 3) {
                                    val valInt = (clean.toIntOrNull() ?: 0).coerceAtMost(100)
                                    tipPercentText = if (valInt > 0) valInt.toString() else clean
                                    tipPercent = valInt
                                }
                            },
                            label = { Text(stringResource(R.string.receipt_allocation_tip_percent)) },
                            placeholder = { Text(stringResource(R.string.receipt_allocation_whole_percent)) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            singleLine = true,
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number)
                        )
                        OutlinedTextField(
                            value = tipAmountText,
                            onValueChange = { tipAmountText = filterPriceInput(it) },
                            label = { Text(stringResource(R.string.receipt_allocation_flat_tip, currencySymbol)) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            singleLine = true,
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal)
                        )
                    }

                    Text(stringResource(R.string.receipt_allocation_discount_label), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(0, 5, 10, 15, 20, 25).forEach { pct ->
                            FilterChip(
                                selected = discountPercent == pct,
                                onClick = {
                                    discountPercent = pct
                                    discountPercentText = if (pct > 0) pct.toString() else ""
                                },
                                label = {
                                    Text(
                                        if (pct == 0) stringResource(R.string.receipt_allocation_no_discount)
                                        else stringResource(R.string.receipt_allocation_percent_off, pct)
                                    )
                                },
                                shape = RoundedCornerShape(10.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = discountPercentText,
                            onValueChange = { input ->
                                val clean = input.filter { it.isDigit() }
                                if (clean.length <= 3) {
                                    val valInt = (clean.toIntOrNull() ?: 0).coerceAtMost(100)
                                    discountPercentText = if (valInt > 0) valInt.toString() else clean
                                    discountPercent = valInt
                                }
                            },
                            label = { Text(stringResource(R.string.receipt_allocation_discount_percent)) },
                            placeholder = { Text(stringResource(R.string.receipt_allocation_whole_percent)) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            singleLine = true,
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number)
                        )
                        OutlinedTextField(
                            value = discountAmountText,
                            onValueChange = { discountAmountText = filterPriceInput(it) },
                            label = { Text(stringResource(R.string.receipt_allocation_flat_discount, currencySymbol)) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            singleLine = true,
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal)
                        )
                    }

                    Text(stringResource(R.string.receipt_allocation_tax_label), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(0, 5, 8, 10, 18, 20).forEach { pct ->
                            FilterChip(
                                selected = taxPercent == pct,
                                onClick = {
                                    taxPercent = pct
                                    taxPercentText = if (pct > 0) pct.toString() else ""
                                },
                                label = {
                                    Text(
                                        if (pct == 0) stringResource(R.string.receipt_allocation_no_tax)
                                        else stringResource(R.string.receipt_allocation_percent_tax, pct)
                                    )
                                },
                                shape = RoundedCornerShape(10.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = taxPercentText,
                            onValueChange = { input ->
                                val clean = input.filter { it.isDigit() }
                                if (clean.length <= 3) {
                                    val valInt = (clean.toIntOrNull() ?: 0).coerceAtMost(100)
                                    taxPercentText = if (valInt > 0) valInt.toString() else clean
                                    taxPercent = valInt
                                }
                            },
                            label = { Text(stringResource(R.string.receipt_allocation_tax_percent)) },
                            placeholder = { Text(stringResource(R.string.receipt_allocation_whole_percent)) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            singleLine = true,
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number)
                        )
                        OutlinedTextField(
                            value = extraTaxAmount,
                            onValueChange = { extraTaxAmount = filterPriceInput(it) },
                            label = { Text(stringResource(R.string.receipt_allocation_extra_tax, currencySymbol)) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            singleLine = true,
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal)
                        )
                    }

                    if (totalDiscount > 0.0 || totalTax > 0.0 || totalTip > 0.0) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                if (totalDiscount > 0.0) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(stringResource(R.string.receipt_allocation_applied_discount), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                        Text("-$currencySymbol${com.finance.splitup.data.LocaleFormats.fixed2(totalDiscount)}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                                if (totalTax > 0.0) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(stringResource(R.string.receipt_allocation_applied_tax), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                        Text("+$currencySymbol${com.finance.splitup.data.LocaleFormats.fixed2(totalTax)}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                                    }
                                }
                                if (totalTip > 0.0) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(stringResource(R.string.receipt_allocation_applied_tip), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                        Text("+$currencySymbol${com.finance.splitup.data.LocaleFormats.fixed2(totalTip)}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                        }
                    }
                    }
                }
            }

            if (isPersonalExpense) {
                Text(stringResource(R.string.receipt_allocation_category), style = SplitUpType.SectionTitle)
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(ExpenseCategories.all) { category ->
                        FilterChip(
                            selected = selectedCategory == category,
                            onClick = { selectedCategory = category },
                            label = { Text(category) },
                            shape = RoundedCornerShape(10.dp)
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.receipt_allocation_expense_date), style = SplitUpType.SectionTitle)
                    DatePickerFieldToModal(
                        selectedDateText = com.finance.splitup.data.DateUtils.formatDisplayDate(expenseDate),
                        onDateSelected = { expenseDate = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = stringResource(R.string.receipt_allocation_expense_date)
                    )
                }

                Text(stringResource(R.string.receipt_allocation_line_items), style = SplitUpType.SectionTitle)
            } else {
                Text(stringResource(R.string.receipt_allocation_select_group), style = SplitUpType.SectionTitle)
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(groups) { group ->
                        val isSelected = selectedGroup?.id == group.id
                        FilterChip(
                            selected = isSelected,
                            onClick = { selectedGroup = group },
                            label = { Text(group.name) },
                            shape = RoundedCornerShape(12.dp)
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.receipt_allocation_expense_date), style = SplitUpType.SectionTitle)
                    DatePickerFieldToModal(
                        selectedDateText = com.finance.splitup.data.DateUtils.formatDisplayDate(expenseDate),
                        onDateSelected = { expenseDate = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = stringResource(R.string.receipt_allocation_expense_date)
                    )
                }

                Text(stringResource(R.string.receipt_allocation_paid_by), style = SplitUpType.SectionTitle)
                selectedGroup?.let { group ->
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(group.members) { member ->
                            val isSelected = selectedPayer == member
                            FilterChip(
                                selected = isSelected,
                                onClick = { selectedPayer = member },
                                label = { Text(member) },
                                leadingIcon = { MemberAvatar(name = member, size = 20.dp) },
                                shape = RoundedCornerShape(12.dp)
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(text = stringResource(R.string.receipt_allocation_split_mode), style = SplitUpType.SectionTitle, modifier = Modifier.weight(1f))
                    SingleChoiceSegmentedButtonRow {
                        SegmentedButton(
                            selected = splitModeEqual,
                            onClick = { splitModeEqual = true },
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
                        ) {
                            Text(stringResource(R.string.receipt_allocation_equal_split))
                        }
                        SegmentedButton(
                            selected = !splitModeEqual,
                            onClick = { splitModeEqual = false },
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
                        ) {
                            Text(stringResource(R.string.receipt_allocation_line_items_mode))
                        }
                    }
                }

                if (!splitModeEqual) {
                    Text(stringResource(R.string.receipt_allocation_assign_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                selectedGroup?.let { group ->
                                    itemAssignments = extracted.lineItems.associate { it.id to group.members }
                                }
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Rounded.Balance, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.receipt_allocation_split_evenly), style = SplitUpType.BodySmallAlt)
                        }
                        OutlinedButton(
                            onClick = {
                                selectedGroup?.let { group ->
                                    val members = group.members
                                    if (members.isNotEmpty()) {
                                        var idx = 0
                                        itemAssignments = extracted.lineItems.associate { item ->
                                            val assignedMember = members[idx % members.size]
                                            idx++
                                            item.id to listOf(assignedMember)
                                        }
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary)
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.receipt_allocation_round_robin), style = SplitUpType.BadgeLabel)
                        }
                    }
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                extracted.lineItems.forEach { item ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(item.name, fontWeight = FontWeight.Medium)
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
                                ) {
                                    Text(
                                        text = "$currencySymbol${com.finance.splitup.data.LocaleFormats.fixed2(item.price)}",
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            if (!isPersonalExpense && !splitModeEqual && selectedGroup != null) {
                                val assigned = itemAssignments[item.id] ?: selectedGroup!!.members
                                LazyRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    items(selectedGroup!!.members) { member ->
                                        val isAssigned = assigned.contains(member)
                                        FilterChip(
                                            selected = isAssigned,
                                            onClick = {
                                                val newAssigned = if (isAssigned) assigned - member else assigned + member
                                                itemAssignments = itemAssignments + (item.id to if (newAssigned.isEmpty()) listOf(member) else newAssigned)
                                            },
                                            label = { Text(member, fontSize = 11.sp) },
                                            leadingIcon = { MemberAvatar(name = member, size = 18.dp) },
                                            shape = RoundedCornerShape(10.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Button(
                onClick = {
                    if (isPersonalExpense) {
                        viewModel.addExpense(
                            title = extracted.merchantName,
                            amount = calculatedTotal,
                            category = selectedCategory,
                            date = expenseDate.ifBlank { "Today" },
                            description = "Scanned receipt",
                            paidBy = "You",
                            currency = extracted.currency,
                            lineItems = extracted.lineItems,
                            receiptImagePath = viewModel.currentReceiptImagePath
                        )
                        viewModel.currentExtractedReceipt = null
                        viewModel.currentReceiptImagePath = null
                        viewModel.targetGroupIdForReceipt = null
                        onExpenseAdded()
                    } else {
                        selectedGroup?.let { group ->
                            val (splitModeStr, memberSplitsMap, splitMembers) = if (splitModeEqual) {
                                Triple("EQUAL", emptyMap<String, Double>(), group.members)
                            } else {
                                val rawSubtotals = mutableMapOf<String, Double>()
                                extracted.lineItems.forEach { item ->
                                    val assigned = itemAssignments[item.id] ?: group.members
                                    if (assigned.isNotEmpty()) {
                                        val share = item.price / assigned.size
                                        assigned.forEach { member ->
                                            rawSubtotals[member] = (rawSubtotals[member] ?: 0.0) + share
                                        }
                                    }
                                }
                                val totalBaseItems = extracted.lineItems.sumOf { it.price }
                                val multiplier = if (totalBaseItems > 0.0) calculatedTotal / totalBaseItems else 1.0
                                val memberTotals = rawSubtotals.mapValues { kotlin.math.round(it.value * multiplier * 100) / 100.0 }.toMutableMap()

                                val totalsSum = kotlin.math.round(memberTotals.values.sum() * 100) / 100.0
                                val diff = kotlin.math.round((calculatedTotal - totalsSum) * 100) / 100.0
                                if (kotlin.math.abs(diff) in 0.009..0.05 && memberTotals.isNotEmpty()) {
                                    val maxKey = memberTotals.maxByOrNull { it.value }?.key ?: memberTotals.keys.first()
                                    memberTotals[maxKey] = kotlin.math.round(((memberTotals[maxKey] ?: 0.0) + diff) * 100) / 100.0
                                }

                                Triple("CUSTOM", memberTotals.toMap(), memberTotals.keys.toList().ifEmpty { group.members })
                            }

                            val lineItemsWithAssignments = extracted.lineItems.map { item ->
                                val assigned = itemAssignments[item.id] ?: group.members
                                item.copy(assignedTo = assigned)
                            }

                            viewModel.addGroupExpense(
                                groupId = group.id,
                                title = extracted.merchantName,
                                amount = calculatedTotal,
                                paidBy = selectedPayer,
                                splitAmong = splitMembers,
                                date = expenseDate.ifBlank { "Today" },
                                currency = extracted.currency,
                                splitMode = splitModeStr,
                                memberSplits = memberSplitsMap,
                                category = selectedCategory,
                                lineItems = lineItemsWithAssignments,
                                receiptImagePath = viewModel.currentReceiptImagePath
                            )
                            viewModel.currentExtractedReceipt = null
                            viewModel.currentReceiptImagePath = null
                            viewModel.targetGroupIdForReceipt = null
                            onExpenseAdded()
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp),
                shape = RoundedCornerShape(16.dp)
            ) {
                Icon(Icons.Rounded.Receipt, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (isPersonalExpense) stringResource(R.string.receipt_allocation_add_personal)
                    else stringResource(R.string.receipt_allocation_add_group),
                    style = SplitUpType.CardTitle
                )
            }
        }
    }
}

