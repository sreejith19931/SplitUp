package com.finance.splitup.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.finance.splitup.R
import com.finance.splitup.data.Currencies
import com.finance.splitup.data.ExpenseCategories
import com.finance.splitup.ui.theme.*
import com.finance.splitup.viewmodel.FinanceViewModel
import java.util.Locale
import kotlin.math.abs
import com.finance.splitup.ui.theme.SplitUpType

/**
 * The split-mode control has two segments side by side, so it cannot grow past
 * its width. "Split Equally" and "Exact amounts" stay on one line at a large
 * text setting, and the scale is capped here in case the labels still do not
 * fit (the same fix as the bottom-bar labels).
 */
internal data class ExpenseMember(
    val key: String,
    val name: String,
    val email: String,
    val isSelf: Boolean,
    val isPending: Boolean
)

/** One key per member row. Same-name accounts get an email-qualified key so
 *  the payer and split checkboxes/amounts stay separate. */
internal fun expenseMemberRows(
    group: com.finance.splitup.data.Group?,
    selfName: String,
    selfEmail: String
): List<ExpenseMember> {
    if (group == null) return emptyList()
    return com.finance.splitup.data.GroupMemberRows.of(group, selfName, selfEmail).map { row ->
        val key = if (row.isNamesake && row.email.isNotBlank()) "${row.name} (${row.email})" else row.name
        ExpenseMember(key, row.name, row.email, row.isSelf, row.isPending)
    }
}

internal const val SPLIT_SEGMENT_MAX_TEXT_SCALE = 1.2f

internal fun splitSegmentTextScale(fontScale: Float): Float =
    if (fontScale > SPLIT_SEGMENT_MAX_TEXT_SCALE) SPLIT_SEGMENT_MAX_TEXT_SCALE else fontScale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddGroupExpenseScreen(
    groupId: String,
    expenseId: String? = null,
    viewModel: FinanceViewModel,
    onBack: () -> Unit,
    onNavigateToScanner: () -> Unit = {}
) {
    val groups by viewModel.groups.collectAsState()
    val group = groups.find { it.id == groupId }
    val existingExpense = remember(group, expenseId) { group?.expenses?.find { it.id == expenseId } }

    var title by rememberSaveable(groupId, expenseId) { mutableStateOf(existingExpense?.title ?: "") }
    var amount by rememberSaveable(groupId, expenseId) { mutableStateOf(existingExpense?.amount?.let { com.finance.splitup.data.LocaleFormats.fixed2(it) } ?: "") }
    var selectedCategory by rememberSaveable(groupId, expenseId) { mutableStateOf(existingExpense?.category ?: ExpenseCategories.FOOD) }
    var selectedCurrency by rememberSaveable(groupId, expenseId) { mutableStateOf(existingExpense?.currency ?: group?.expenses?.firstOrNull()?.currency ?: viewModel.defaultCurrency) }
    var expandedCurrencyDropdown by remember { mutableStateOf(false) }
    var expandedCategoryDropdown by remember { mutableStateOf(false) }
    val currentUserName = viewModel.currentUserName
    // One row per member account. A namesake row gets an email-qualified key
    // so the payer and split checkboxes/amounts stay separate.
    val memberRows = remember(group, currentUserName, viewModel.currentUserEmail) {
        expenseMemberRows(group, currentUserName, viewModel.currentUserEmail)
    }
    fun keyForLegacyMember(text: String): String =
        memberRows.firstOrNull { it.key == text || it.name == text || (it.email.isNotBlank() && it.email.equals(text, true)) }?.key ?: text
    var paidBy by rememberSaveable(groupId, expenseId) {
        mutableStateOf(
            existingExpense?.paidBy?.let { keyForLegacyMember(it) }
                ?: memberRows.firstOrNull { it.isSelf && !it.isPending }?.key
                ?: currentUserName
        )
    }
    var expenseDate by rememberSaveable(groupId, expenseId) { mutableStateOf(existingExpense?.date ?: "Today") }
    var splitMode by rememberSaveable(groupId, expenseId) { mutableStateOf(existingExpense?.splitMode ?: "EQUAL") } // "EQUAL" or "CUSTOM"
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isSubmitting by remember { mutableStateOf(false) }
    var showSingleParticipantWarning by remember { mutableStateOf(false) }
    // QA #11: a tap inside the Amount box must move focus there.
    val amountFocusRequester = remember { FocusRequester() }

    val currencySymbol = Currencies.getSymbol(selectedCurrency)

    val splitAmong = rememberSaveable(
        groupId, expenseId,
        saver = listSaver(
            save = { state -> state.entries.flatMap { listOf(it.key, it.value) } },
            restore = { flat -> mutableStateMapOf<String, Boolean>().apply { for (i in flat.indices step 2) put(flat[i] as String, flat[i + 1] as Boolean) } }
        )
    ) {
        mutableStateMapOf<String, Boolean>().apply {
            val defaultMembers = existingExpense?.splitAmong?.ifEmpty { null }
                ?: existingExpense?.memberSplits?.keys?.toList()
                ?: group?.members
                ?: emptyList()
            memberRows.forEach { member ->
                // #29: a new shared expense starts split among everyone. The old
                // default ticked only "You", so a "shared" amount silently
                // became 100% the creator's debt.
                this[member.key] = if (existingExpense != null) {
                    defaultMembers.any { it == member.key || it == member.name }
                } else true
            }
        }
    }

    val customAmounts = rememberSaveable(
        groupId, expenseId,
        saver = listSaver(
            save = { state -> state.entries.flatMap { listOf(it.key, it.value) } },
            restore = { flat -> mutableStateMapOf<String, String>().apply { for (i in flat.indices step 2) put(flat[i] as String, flat[i + 1] as String) } }
        )
    ) {
        mutableStateMapOf<String, String>().apply {
            memberRows.forEach { member ->
                this[member.key] = existingExpense?.memberSplits?.get(member.key)?.let { com.finance.splitup.data.LocaleFormats.fixed2(it) }
                    ?: existingExpense?.memberSplits?.get(member.name)?.let { com.finance.splitup.data.LocaleFormats.fixed2(it) }
                    ?: ""
            }
        }
    }

    var editableLineItems by remember(existingExpense) {
        mutableStateOf(existingExpense?.lineItems ?: emptyList())
    }
    var lineItemPriceStrings by remember(editableLineItems) {
        mutableStateOf(editableLineItems.associate { it.id to formatInputNumber(it.price) })
    }

    // #31: the save action lives in the Scaffold bottom bar so it is always on
    // screen, above the keyboard.
    val rawAmount = amount.parseAmount()
    // An unreadable date is passed on as typed, and the view model says so
    // instead of saving it as today.
    val finalDate = com.finance.splitup.data.DateUtils.normalizeExpenseDate(expenseDate) ?: expenseDate
    val activeSplit = splitAmong.filter { it.value }.keys.toList()
    val customSum = memberRows.filter { splitAmong[it.key] == true }.sumOf { customAmounts[it.key]?.parseAmount() ?: 0.0 }
    val diffCent = rawAmount - customSum
    val isSplitValid = if (splitMode == "EQUAL") {
        activeSplit.isNotEmpty()
    } else {
        abs(diffCent) <= 0.02 && rawAmount > 0.0
    }
    val isFormValid = title.isNotBlank() && rawAmount > 0.0 && isSplitValid && !isSubmitting

    // Single save funnel for both split modes and the add/edit cases.
    fun saveExpense(activeSplit: List<String>, mode: String, memberSplits: Map<String, Double>) {
        if (existingExpense != null) {
            viewModel.updateGroupExpense(
                groupId,
                existingExpense.copy(
                    title = title,
                    amount = abs(rawAmount),
                    paidBy = paidBy,
                    date = finalDate,
                    splitAmong = activeSplit,
                    currency = selectedCurrency,
                    splitMode = mode,
                    memberSplits = memberSplits,
                    category = selectedCategory,
                    lineItems = editableLineItems
                )
            )
        } else {
            viewModel.addGroupExpense(
                groupId = groupId,
                title = title,
                amount = abs(rawAmount),
                paidBy = paidBy,
                splitAmong = activeSplit,
                date = finalDate,
                currency = selectedCurrency,
                splitMode = mode,
                memberSplits = memberSplits,
                category = selectedCategory,
                lineItems = editableLineItems
            )
        }
        onBack()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (existingExpense != null) stringResource(R.string.add_group_expense_title_edit)
                        else stringResource(R.string.add_group_expense_title_add),
                        style = SplitUpType.ScreenSubtitle
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.add_group_expense_back)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        },
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.background,
                tonalElevation = 3.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .imePadding()
                        .navigationBarsPadding()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (errorMessage != null) {
                        Text(
                            text = errorMessage!!,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    // Read before the click handler: a string read inside a
                    // lambda would not follow a language change.
                    val saveErrorTitle = stringResource(R.string.add_group_expense_error_title)
                    val saveErrorAmount = stringResource(R.string.add_group_expense_error_amount)
                    val saveErrorMember = stringResource(R.string.add_group_expense_error_member)
                    val saveErrorSingle = stringResource(R.string.add_group_expense_error_single_participant)
                    val saveErrorSplitFormat = stringResource(R.string.add_group_expense_error_split_mismatch)
                    val saveLabel = if (existingExpense != null) {
                        stringResource(R.string.add_group_expense_save_edit)
                    } else {
                        stringResource(R.string.add_group_expense_save_add)
                    }
                    Button(
                        enabled = isFormValid,
                        onClick = {
                            if (title.isBlank()) {
                                errorMessage = saveErrorTitle
                            } else if (rawAmount <= 0.0) {
                                errorMessage = saveErrorAmount
                            } else if (splitMode == "EQUAL" && activeSplit.isEmpty()) {
                                errorMessage = saveErrorMember
                            } else if (splitMode == "EQUAL" && activeSplit.size == 1 && group != null) {
                                // #29: never save a "shared" expense that lands on
                                // one person without saying so first.
                                if (!showSingleParticipantWarning) {
                                    showSingleParticipantWarning = true
                                    errorMessage = saveErrorSingle
                                } else {
                                    isSubmitting = true
                                    saveExpense(activeSplit, "EQUAL", emptyMap())
                                }
                            } else if (splitMode == "CUSTOM") {
                                if (abs(diffCent) > 0.02) {
                                    errorMessage = String.format(
                                        saveErrorSplitFormat,
                                        "$currencySymbol${com.finance.splitup.data.LocaleFormats.fixed2(customSum)}",
                                        "$currencySymbol${com.finance.splitup.data.LocaleFormats.fixed2(rawAmount)}"
                                    )
                                } else {
                                    isSubmitting = true
                                    val initialSplitsMap = memberRows.filter { splitAmong[it.key] == true }.associate { it.key to (customAmounts[it.key]?.parseAmount() ?: 0.0) }.toMutableMap()
                                    if (abs(diffCent) > 0.0001) {
                                        // Round the remainder onto the payer, or onto
                                        // the first split member when the payer isn't
                                        // part of the split — otherwise the cent is
                                        // silently lost and the saved split no longer
                                        // sums to the expense amount.
                                        val remainderKey = if (initialSplitsMap.containsKey(paidBy)) paidBy
                                        else initialSplitsMap.keys.firstOrNull()
                                        if (remainderKey != null) {
                                            initialSplitsMap[remainderKey] = (initialSplitsMap[remainderKey] ?: 0.0) + diffCent
                                        }
                                    }
                                    val memberSplitsMap = initialSplitsMap.toMap()
                                    saveExpense(activeSplit, "CUSTOM", memberSplitsMap)
                                }
                            } else {
                                isSubmitting = true
                                saveExpense(activeSplit, "EQUAL", emptyMap())
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isFormValid) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = if (isFormValid) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    ) {
                        Icon(Icons.Rounded.Check, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(saveLabel, style = SplitUpType.CardTitle)
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                onClick = onNavigateToScanner,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                tonalElevation = 2.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.tertiary,
                        contentColor = MaterialTheme.colorScheme.onTertiary,
                        modifier = Modifier.size(44.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ReceiptLong,
                                contentDescription = stringResource(R.string.add_group_expense_scan_receipt),
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(16.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(text = stringResource(R.string.add_group_expense_scan_receipt), style = SplitUpType.RowTitle, color = MaterialTheme.colorScheme.onTertiaryContainer)
                            Spacer(modifier = Modifier.width(6.dp))
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.tertiary,
                                contentColor = MaterialTheme.colorScheme.onTertiary
                            ) {}
                        }
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.7f)
                    )
                }
            }
            OutlinedTextField(
                value = title,
                onValueChange = {
                    title = it
                    errorMessage = null
                    if (it.isNotBlank()) {
                        selectedCategory = detectCategoryFromTitle(it)
                    }
                },
                label = { Text(stringResource(R.string.add_group_expense_title_label)) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                singleLine = true,
                isError = errorMessage != null && title.isBlank()
            )

            // Auto Suggestions
            val defaultMerchants = listOf("Starbucks", "Whole Foods", "Trader Joe's", "Uber", "Lyft", "Amazon", "Target", "Netflix", "Spotify", "Rent", "Electricity", "Internet", "Dinner", "Groceries", "Taxi", "Movie", "Gas")
            val historicalTitles = group?.expenses?.map { it.title }?.filter { it.isNotBlank() } ?: emptyList()
            val suggestionPool = remember(group) { (defaultMerchants + historicalTitles).distinct() }
            val filteredSuggestions = remember(title, suggestionPool) {
                if (title.isBlank()) emptyList()
                else suggestionPool.filter { it.contains(title, ignoreCase = true) && !it.equals(title, ignoreCase = true) }.take(5)
            }

            if (filteredSuggestions.isNotEmpty()) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(filteredSuggestions) { suggestion ->
                        SuggestionChip(
                            onClick = {
                                title = suggestion
                                selectedCategory = detectCategoryFromTitle(suggestion)
                            },
                            label = { Text(suggestion, style = SplitUpType.Caption) }
                        )
                    }
                }
            }

            // Category dropdown menu
            ExposedDropdownMenuBox(
                expanded = expandedCategoryDropdown,
                onExpandedChange = { expandedCategoryDropdown = it }
            ) {
                OutlinedTextField(
                    value = selectedCategory,
                    onValueChange = {},
                    readOnly = true,
                    singleLine = true,
                    label = { Text(stringResource(R.string.add_group_expense_category)) },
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
                    ExpenseCategories.expenseCategories.forEach { category ->
                        DropdownMenuItem(
                            text = { Text(category) },
                            onClick = {
                                selectedCategory = category
                                expandedCategoryDropdown = false
                                if (title.isNotBlank()) {
                                    viewModel.learnCategory(title, category)
                                }
                            }
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = amount,
                    onValueChange = {
                        // Keep one decimal separator (comma or dot) so 12,50 is
                        // parsed as 12.50 instead of being joined into 1250.
                        amount = filterPriceInput(it)
                        errorMessage = null
                        showSingleParticipantWarning = false
                    },
                    label = { Text(stringResource(R.string.add_group_expense_amount_label, currencySymbol)) },
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(amountFocusRequester)
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    if (event.type == PointerEventType.Press) {
                                        amountFocusRequester.requestFocus()
                                    }
                                }
                            }
                        },
                    shape = RoundedCornerShape(12.dp),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    isError = errorMessage != null && amount.parseAmount() <= 0
                )

                // Currency Dropdown
                ExposedDropdownMenuBox(
                    expanded = expandedCurrencyDropdown,
                    onExpandedChange = { expandedCurrencyDropdown = it },
                    modifier = Modifier.widthIn(min = 135.dp, max = 175.dp)
                ) {
                    OutlinedTextField(
                        value = "${Currencies.getFlag(selectedCurrency)} $selectedCurrency",
                        onValueChange = {},
                        readOnly = true,
                        singleLine = true,
                        label = { Text(stringResource(R.string.add_group_expense_currency)) },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expandedCurrencyDropdown) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, true),
                        shape = RoundedCornerShape(12.dp)
                    )
                    ExposedDropdownMenu(
                        expanded = expandedCurrencyDropdown,
                        onDismissRequest = { expandedCurrencyDropdown = false }
                    ) {
                        Currencies.all.forEach { currency ->
                            DropdownMenuItem(
                                text = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(Currencies.getFlag(currency), style = SplitUpType.BodyRegular)
                                        Text(currency)
                                    }
                                },
                                onClick = {
                                    selectedCurrency = currency
                                    expandedCurrencyDropdown = false
                                }
                            )
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // #30: no heading that repeats the field label.
                DatePickerFieldToModal(
                    selectedDateText = com.finance.splitup.data.DateUtils.formatDisplayDate(expenseDate),
                    onDateSelected = { expenseDate = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = stringResource(R.string.add_group_expense_date_label)
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("Today", "Yesterday").forEach { quickDate ->
                        val isSelected = expenseDate == quickDate || com.finance.splitup.data.DateUtils.formatDisplayDate(expenseDate).startsWith(quickDate, ignoreCase = true)
                        val quickDateLabel = if (quickDate == "Today") {
                            stringResource(R.string.add_group_expense_today)
                        } else {
                            stringResource(R.string.add_group_expense_yesterday)
                        }
                        FilterChip(
                            selected = isSelected,
                            onClick = { expenseDate = quickDate },
                            label = { Text(quickDateLabel, style = SplitUpType.Caption) },
                            shape = RoundedCornerShape(10.dp)
                        )
                    }
                }
            }

            // One person from a list of taps: a drop-down, never typed text. The
            // rows follow the member list, so two accounts with the same name keep
            // their own row (two-phone QA, 11 Dec).
            val payerRows = remember(memberRows) { memberRows.filter { !it.isPending } }
            var payerMenuOpen by remember { mutableStateOf(false) }
            if (group != null) {
                ExposedDropdownMenuBox(
                    expanded = payerMenuOpen,
                    onExpandedChange = { payerMenuOpen = it }
                ) {
                    OutlinedTextField(
                        value = payerRows.firstOrNull { it.key == paidBy }?.let { row ->
                            if (row.isSelf) "You" else row.name
                        } ?: if (paidBy == "You") "You" else paidBy,
                        onValueChange = {},
                        readOnly = true,
                        singleLine = true,
                        label = { Text(stringResource(R.string.add_group_expense_paid_by)) },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = payerMenuOpen) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, true),
                        shape = RoundedCornerShape(12.dp)
                    )
                    ExposedDropdownMenu(
                        expanded = payerMenuOpen,
                        onDismissRequest = { payerMenuOpen = false }
                    ) {
                        payerRows.forEach { row ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        if (row.email.isNotBlank() && memberRows.count { it.name == row.name } > 1)
                                            "${if (row.isSelf) "You" else row.name} · ${row.email}"
                                        else if (row.isSelf) "You" else row.name
                                    )
                                },
                                leadingIcon = { MemberAvatar(name = row.name, size = 22.dp) },
                                onClick = {
                                    paidBy = row.key
                                    payerMenuOpen = false
                                }
                            )
                        }
                    }
                }
            }

            // Split Mode Toggle
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.add_group_expense_split_method), style = SplitUpType.SectionTitle)
                // The two segments share one line: the labels never wrap, and
                // the text scale is capped so both still fit at 2.0x text.
                val density = LocalDensity.current
                CompositionLocalProvider(
                    LocalDensity provides Density(density.density, fontScale = splitSegmentTextScale(density.fontScale))
                ) {
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        SegmentedButton(
                            selected = splitMode == "EQUAL",
                            onClick = { splitMode = "EQUAL" },
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                            icon = { SegmentedButtonDefaults.Icon(active = splitMode == "EQUAL") }
                        ) {
                            Text(
                                stringResource(R.string.add_group_expense_split_equally),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        SegmentedButton(
                            selected = splitMode == "CUSTOM",
                            onClick = { splitMode = "CUSTOM" },
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                            icon = { SegmentedButtonDefaults.Icon(active = splitMode == "CUSTOM") }
                        ) {
                            Text(
                                stringResource(R.string.add_group_expense_exact_amounts),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            if (splitMode == "EQUAL") {
                Text(stringResource(R.string.add_group_expense_split_among), style = SplitUpType.SectionTitle)
                val participantCount = memberRows.count { splitAmong[it.key] == true }
                if (group != null && participantCount == 1) {
                    // #29: say out loud that a one-person "split" is not shared.
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stringResource(R.string.add_group_expense_single_participant_warning),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
                memberRows.forEach { member ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                MemberAvatar(name = member.name, size = 32.dp)
                                Text(
                                    if (member.isSelf) "You" else member.name,
                                    fontWeight = FontWeight.Medium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                )
                            }
                            Checkbox(
                                checked = splitAmong[member.key] == true,
                                onCheckedChange = { checked ->
                                    splitAmong[member.key] = checked
                                    showSingleParticipantWarning = false
                                    errorMessage = null
                                }
                            )
                        }
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.add_group_expense_enter_exact), style = SplitUpType.SectionTitle)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                val total = amount.parseAmount()
                                val allKeys = splitAmong.keys.toList()
                                val selectedMembers = allKeys.filter { splitAmong[it] == true }
                                if (total > 0.0 && selectedMembers.isNotEmpty()) {
                                    val shares = com.finance.splitup.domain.MoneyMath.splitEvenlyInMinorUnits(
                                        com.finance.splitup.domain.MoneyMath.toMinorUnits(total), selectedMembers.size
                                    )
                                    allKeys.forEach { member ->
                                        val index = selectedMembers.indexOf(member)
                                        if (index >= 0) {
                                            customAmounts[member] = com.finance.splitup.data.LocaleFormats.fixed2(
                                                com.finance.splitup.domain.MoneyMath.fromMinorUnits(shares[index])
                                            )
                                        } else {
                                            customAmounts[member] = "0.00"
                                        }
                                    }
                                }
                            },
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(stringResource(R.string.add_group_expense_split_equally), style = SplitUpType.Caption)
                        }

                        OutlinedButton(
                            onClick = {
                                val total = amount.parseAmount()
                                if (total > 0.0) {
                                    val otherSum = splitAmong.keys.filter { splitAmong[it] == true && it != paidBy }.sumOf { customAmounts[it]?.parseAmount() ?: 0.0 }
                                    val remainingForPayer = maxOf(0.0, total - otherSum)
                                    splitAmong[paidBy] = true
                                    customAmounts[paidBy] = com.finance.splitup.data.LocaleFormats.fixed2(remainingForPayer)
                                }
                            },
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(stringResource(R.string.add_group_expense_assign_rest), style = SplitUpType.Caption)
                        }

                        OutlinedButton(
                            onClick = {
                                splitAmong.keys.forEach { member ->
                                    customAmounts[member] = "0.00"
                                }
                            },
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(stringResource(R.string.add_group_expense_clear_all), style = SplitUpType.Caption)
                        }
                    }
                }
                memberRows.forEach { member ->
                    val isChecked = splitAmong[member.key] == true
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = if (isChecked) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Checkbox(
                                    checked = isChecked,
                                    onCheckedChange = { checked ->
                                        splitAmong[member.key] = checked
                                        if (!checked) {
                                            customAmounts[member.key] = "0.00"
                                        }
                                    }
                                )
                                MemberAvatar(name = member.name, size = 32.dp)
                                Text(if (member.isSelf) "You" else member.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            }
                            if (isChecked) {
                                OutlinedTextField(
                                    value = customAmounts[member.key] ?: "",
                                    onValueChange = { newVal ->
                                        customAmounts[member.key] = filterPriceInput(newVal)
                                        errorMessage = null
                                    },
                                    label = { Text(stringResource(R.string.add_group_expense_amount_label, currencySymbol)) },
                                    modifier = Modifier.widthIn(min = 100.dp, max = 130.dp),
                                    shape = RoundedCornerShape(12.dp),
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                                )
                            } else {
                                Text(stringResource(R.string.add_group_expense_excluded), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }

                val totalAmt = amount.parseAmount()
                val customSum = memberRows.filter { splitAmong[it.key] == true }.sumOf { customAmounts[it.key]?.parseAmount() ?: 0.0 }
                val diff = totalAmt - customSum
                val isFullyAllocated = abs(diff) < 0.01 && totalAmt > 0.0
                val allocProgress = if (totalAmt > 0) (customSum / totalAmt).coerceIn(0.0, 1.0).toFloat() else 0f

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (isFullyAllocated) EmeraldSuccess.copy(alpha = 0.15f) else CrimsonDanger.copy(alpha = 0.15f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (isFullyAllocated) stringResource(R.string.add_group_expense_split_matched)
                                else stringResource(R.string.add_group_expense_split_incomplete),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (isFullyAllocated) EmeraldSuccess else CrimsonDanger
                            )
                            Text(
                                text = stringResource(
                                    R.string.add_group_expense_allocated,
                                    "$currencySymbol${com.finance.splitup.data.LocaleFormats.fixed2(customSum)}",
                                    "$currencySymbol${com.finance.splitup.data.LocaleFormats.fixed2(totalAmt)}"
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        LinearProgressIndicator(
                            progress = { allocProgress },
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                            color = if (isFullyAllocated) EmeraldSuccess else CrimsonDanger,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                        if (!isFullyAllocated) {
                            Text(
                                text = if (diff > 0) {
                                    stringResource(
                                        R.string.add_group_expense_remaining,
                                        "$currencySymbol${com.finance.splitup.data.LocaleFormats.fixed2(diff)}"
                                    )
                                } else {
                                    stringResource(
                                        R.string.add_group_expense_overallocated,
                                        "$currencySymbol${com.finance.splitup.data.LocaleFormats.fixed2(abs(diff))}"
                                    )
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = CrimsonDanger
                            )
                        }
                    }
                }
            }

            // Scanned Receipt Line Items Editor
            if (editableLineItems.isNotEmpty() || existingExpense?.receiptImagePath != null) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                stringResource(R.string.add_group_expense_line_items, editableLineItems.size),
                                style = SplitUpType.RowTitle
                            )
                            val newItemName = stringResource(R.string.add_group_expense_new_item)
                            TextButton(
                                onClick = {
                                    val newId = java.util.UUID.randomUUID().toString()
                                    val newItem = com.finance.splitup.data.ReceiptLineItem(
                                        id = newId,
                                        name = newItemName,
                                        price = 0.0
                                    )
                                    editableLineItems = editableLineItems + newItem
                                    lineItemPriceStrings = lineItemPriceStrings + (newId to "")
                                }
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(stringResource(R.string.add_group_expense_add_item), style = SplitUpType.Caption)
                            }
                        }

                        editableLineItems.forEach { item ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = item.name,
                                    onValueChange = { newName ->
                                        editableLineItems = editableLineItems.map { if (it.id == item.id) it.copy(name = newName) else it }
                                    },
                                    label = { Text(stringResource(R.string.add_group_expense_item_name)) },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(10.dp),
                                    singleLine = true
                                )
                                OutlinedTextField(
                                    value = lineItemPriceStrings[item.id] ?: formatInputNumber(item.price),
                                    onValueChange = { newPriceStr ->
                                        val filtered = filterPriceInput(newPriceStr)
                                        lineItemPriceStrings = lineItemPriceStrings + (item.id to filtered)
                                        val newPrice = filtered.parseAmount()
                                        editableLineItems = editableLineItems.map { if (it.id == item.id) it.copy(price = newPrice) else it }
                                    },
                                    label = { Text(stringResource(R.string.add_group_expense_price_label, currencySymbol)) },
                                    modifier = Modifier.width(110.dp),
                                    shape = RoundedCornerShape(10.dp),
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                                )
                                IconButton(
                                    onClick = {
                                        editableLineItems = editableLineItems.filter { it.id != item.id }
                                        lineItemPriceStrings = lineItemPriceStrings - item.id
                                    },
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = stringResource(R.string.add_group_expense_delete_item),
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))
        }
    }
}
