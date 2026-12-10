package com.finance.splitup.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.finance.splitup.data.Currencies
import com.finance.splitup.viewmodel.FinanceViewModel
import com.finance.splitup.ui.theme.SplitUpType

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReceiptExtractionScreen(
    viewModel: FinanceViewModel,
    onBack: () -> Unit,
    onProceedToAllocate: () -> Unit
) {
    val scannedReceipt = viewModel.currentExtractedReceipt

    if (scannedReceipt == null) {
        // No receipt scanned (e.g. process death restored this screen). Never
        // fabricate one — send the user back to the scanner.
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(Icons.Rounded.DocumentScanner, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(56.dp))
            Spacer(modifier = Modifier.height(12.dp))
            Text("No receipt scanned", style = SplitUpType.CardTitle)
            Text(
                "Scan a receipt to review and allocate it.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(16.dp))
            Button(onClick = onBack, shape = RoundedCornerShape(16.dp)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Back to Scanner")
            }
        }
        return
    }
    val currentReceipt = scannedReceipt

    var merchant by remember(currentReceipt) { mutableStateOf(currentReceipt.merchantName) }
    var totalAmount by remember(currentReceipt) { mutableStateOf(formatInputNumber(currentReceipt.totalAmount)) }
    var taxAmount by remember(currentReceipt) { mutableStateOf(formatInputNumber(currentReceipt.taxAmount)) }
    var tipAmount by remember(currentReceipt) { mutableStateOf(formatInputNumber(currentReceipt.tipAmount)) }
    var dateText by remember(currentReceipt) { mutableStateOf(currentReceipt.date.ifBlank { "Today" }) }
    // Netto (amount before tax, common on German receipts). Shown only when the
    // scan actually detected it, so plain receipts stay uncluttered.
    var nettoAmount by remember(currentReceipt) { mutableStateOf(formatInputNumber(currentReceipt.subtotal)) }
    val showNettoField = currentReceipt.subtotal > 0.0 || currentReceipt.taxAmount > 0.0
    var lineItems by remember(currentReceipt) { mutableStateOf(currentReceipt.lineItems) }
    var itemPriceStrings by remember(currentReceipt) {
        mutableStateOf(currentReceipt.lineItems.associate { it.id to formatInputNumber(it.price) })
    }

    val currencySymbol = Currencies.getSymbol(currentReceipt.currency)
    val confidencePct = (currentReceipt.confidenceScore * 100).toInt()

    val parsedTotal = totalAmount.parseAmount()
    val parsedTax = taxAmount.parseAmount()
    val parsedTip = tipAmount.parseAmount()
    val parsedNetto = nettoAmount.parseAmount()
    val itemsSum = lineItems.sumOf { (itemPriceStrings[it.id] ?: formatInputNumber(it.price)).parseAmount() }
    // The printed NETTO/SUBTOTAL is authoritative when OCR found it — item
    // rows are noisy (skipped, mis-parsed or truncated). Building expected
    // total from itemsSum while a stated subtotal exists is what made the
    // discrepancy screen double-count tax/total rows.
    val itemsBase = if (parsedNetto > 0.0) parsedNetto else itemsSum
    val expectedTotal = itemsBase + parsedTax + parsedTip
    val diff = kotlin.math.abs(parsedTotal - expectedTotal)
    val isTotalMatched = diff <= 0.01

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Extracted Receipt Details", style = SplitUpType.ScreenSubtitle) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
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
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("ML Kit OCR Scan Results", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f))
                        Badge(containerColor = MaterialTheme.colorScheme.primary) {
                            Text("Confidence $confidencePct%", modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp), color = MaterialTheme.colorScheme.onPrimary)
                        }
                    }

                    // OCR read almost nothing (e.g. blurry photo, faint print):
                    // tell the user up front instead of a bare "Unrecognized Receipt".
                    if (currentReceipt.merchantName == "Unrecognized Receipt" && currentReceipt.totalAmount == 0.0) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.errorContainer
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Rounded.Info, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.size(18.dp))
                                Text(
                                    "We couldn't read much from this photo — please fill in the details below or retake it with better lighting.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = merchant,
                        onValueChange = { merchant = it },
                        label = { Text("Merchant Name") },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        singleLine = true
                    )

                    DatePickerFieldToModal(
                        selectedDateText = dateText,
                        onDateSelected = { dateText = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = "Receipt Date"
                    )

                    if (showNettoField) {
                        OutlinedTextField(
                            value = nettoAmount,
                            onValueChange = { nettoAmount = filterPriceInput(it) },
                            label = { Text("Netto — before tax ($currencySymbol)") },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = totalAmount,
                            onValueChange = { totalAmount = filterPriceInput(it) },
                            label = { Text("Total ($currencySymbol)") },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(14.dp),
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                        )
                        OutlinedTextField(
                            value = taxAmount,
                            onValueChange = { taxAmount = filterPriceInput(it) },
                            label = { Text("Tax ($currencySymbol)") },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(14.dp),
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                        )
                        OutlinedTextField(
                            value = tipAmount,
                            onValueChange = { tipAmount = filterPriceInput(it) },
                            label = { Text("Tip ($currencySymbol)") },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(14.dp),
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                        )
                    }

                    // Total Matching & Recalculate helper (subtotal-first, same
                    // rule as the top-level match check above)
                    val parsedTotal = totalAmount.parseAmount()
                    val parsedTax = taxAmount.parseAmount()
                    val parsedTip = tipAmount.parseAmount()
                    val itemsSum = lineItems.sumOf { (itemPriceStrings[it.id] ?: formatInputNumber(it.price)).parseAmount() }
                    // QA defect #24: the item prices are the source of truth. Using the
                    // net amount here made "Match Total" write the net value into the
                    // total and then report a match against it while the items summed
                    // to a different number.
                    val expectedTotal = if (itemsSum > 0.0) itemsSum + parsedTax + parsedTip else parsedNetto + parsedTax + parsedTip
                    val diff = kotlin.math.abs(parsedTotal - expectedTotal)
                    val isTotalMatched = parsedTotal > 0.0 && expectedTotal > 0.0 && diff <= 0.01

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (isTotalMatched) MaterialTheme.colorScheme.surface.copy(alpha = 0.5f) else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(text = if (isTotalMatched) "✅ Total matches item prices" else "⚠️ Discrepancy: $currencySymbol${String.format(java.util.Locale.US, "%.2f", diff)}", style = SplitUpType.BadgeLabel, color = if (isTotalMatched) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                                Text(
                                    text = "Items Sum: $currencySymbol${String.format(java.util.Locale.US, "%.2f", itemsSum)}" + (if (parsedTax > 0 || parsedTip > 0) " (+ Tax/Tip: $currencySymbol${String.format(java.util.Locale.US, "%.2f", parsedTax + parsedTip)})" else ""),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (!isTotalMatched || parsedTotal == 0.0) {
                                FilledTonalButton(
                                    onClick = {
                                        totalAmount = formatInputNumber(expectedTotal)
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Icon(Icons.Rounded.Calculate, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Match Total", style = SplitUpType.ChipLabel)
                                }
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text = "Detected Line Items (${lineItems.size})", style = SplitUpType.SectionTitle, modifier = Modifier.weight(1f))
                OutlinedButton(
                    onClick = {
                        val newId = java.util.UUID.randomUUID().toString()
                        val newItem = com.finance.splitup.data.ReceiptLineItem(
                            id = newId,
                            name = "New Item",
                            price = 0.0
                        )
                        lineItems = lineItems + newItem
                        itemPriceStrings = itemPriceStrings + (newId to "")
                    },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Add Item", style = SplitUpType.Caption, maxLines = 1, softWrap = false)
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                lineItems.forEach { item ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = item.name,
                                onValueChange = { newName ->
                                    lineItems = lineItems.map { if (it.id == item.id) it.copy(name = newName) else it }
                                },
                                label = { Text("Item") },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                                singleLine = true
                            )
                            OutlinedTextField(
                                value = itemPriceStrings[item.id] ?: formatInputNumber(item.price),
                                onValueChange = { newPriceStr ->
                                    val filtered = filterPriceInput(newPriceStr)
                                    itemPriceStrings = itemPriceStrings + (item.id to filtered)
                                    val newPrice = filtered.parseAmount()
                                    lineItems = lineItems.map { if (it.id == item.id) it.copy(price = newPrice) else it }
                                },
                                label = { Text("Price") },
                                modifier = Modifier.width(110.dp),
                                shape = RoundedCornerShape(10.dp),
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                            )
                            IconButton(
                                onClick = {
                                    lineItems = lineItems.filter { it.id != item.id }
                                    itemPriceStrings = itemPriceStrings - item.id
                                },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Delete item",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }

            if (!isTotalMatched) {
                Text(
                    text = "⚠️ Price discrepancy detected ($currencySymbol${String.format(java.util.Locale.US, "%.2f", diff)}). Please match total or adjust items before proceeding.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }

            Button(
                onClick = {
                    val updatedLineItems = lineItems.map { item ->
                        val priceStr = itemPriceStrings[item.id] ?: formatInputNumber(item.price)
                        item.copy(price = priceStr.parseAmount())
                    }
                    val newTotal = if (parsedTotal > 0.0) parsedTotal else itemsSum
                    viewModel.currentExtractedReceipt = currentReceipt.copy(
                        merchantName = merchant,
                        date = dateText.ifBlank { "Today" },
                        totalAmount = newTotal,
                        subtotal = if (showNettoField) nettoAmount.parseAmount() else currentReceipt.subtotal,
                        taxAmount = parsedTax,
                        tipAmount = parsedTip,
                        lineItems = updatedLineItems
                    )
                    onProceedToAllocate()
                },
                enabled = isTotalMatched,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp),
                shape = RoundedCornerShape(16.dp)
            ) {
                Icon(Icons.Rounded.Group, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Proceed to Cost Allocation", style = SplitUpType.CardTitle)
            }
        }
    }
}
