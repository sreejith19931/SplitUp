package com.finance.splitup.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.finance.splitup.R
import com.finance.splitup.data.Currencies
import com.finance.splitup.ui.theme.*
import com.finance.splitup.viewmodel.FinanceViewModel
import java.util.Locale
import com.finance.splitup.ui.theme.SplitUpType

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlobalSearchScreen(
    viewModel: FinanceViewModel,
    onBack: () -> Unit,
    onNavigateToEditExpense: (String) -> Unit,
    onNavigateToGroupDetail: (String) -> Unit
) {
    val expenses by viewModel.expenses.collectAsState()
    val groups by viewModel.groups.collectAsState()

    var query by remember { mutableStateOf("") }
    var resultFilter by remember { mutableStateOf("All") } // "All", "Personal", "Groups", "Group expenses"
    val context = LocalContext.current
    val prefs = remember { com.finance.splitup.data.EncryptedPrefs.getPreferences(context, "splitup_prefs") }
    var recentSearches by remember {
        mutableStateOf(prefs.getStringSet("recent_searched_queries", emptySet())?.toList() ?: emptyList())
    }

    fun saveSearchQuery(q: String) {
        val trimmed = q.trim()
        if (trimmed.length < 2) return
        val updated = listOf(trimmed) + (recentSearches.filter { !it.equals(trimmed, ignoreCase = true) })
        val limited = updated.take(5)
        recentSearches = limited
        prefs.edit().putStringSet("recent_searched_queries", limited.toSet()).apply()
    }

    // The filter values are keys the code compares; the chips show the device language.
    val filterLabels = mapOf(
        "All" to stringResource(R.string.search_filter_all),
        "Personal" to stringResource(R.string.search_filter_personal),
        "Groups" to stringResource(R.string.search_filter_groups),
        "Group expenses" to stringResource(R.string.search_filter_group_expenses)
    )
    val youLabel = stringResource(R.string.search_you)

    val focusRequester = remember { FocusRequester() }

    // Save recents only after the user stops typing — saving on every
    // keystroke polluted the list with partial words ("co", "cof", "coff").
    LaunchedEffect(query) {
        if (query.trim().length >= 2) {
            kotlinx.coroutines.delay(1200)
            if (query.trim().length >= 2) saveSearchQuery(query)
        }
    }

    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(100)
        try {
            focusRequester.requestFocus()
        } catch (_: Exception) {}
    }

    val currencySymbol = Currencies.getSymbol(viewModel.defaultCurrency)

    val matchedPersonalExpenses = remember(expenses, query) {
        if (query.isBlank()) emptyList()
        else expenses.filter {
            it.title.contains(query, ignoreCase = true) ||
            it.category.contains(query, ignoreCase = true) ||
            it.description.contains(query, ignoreCase = true) ||
            it.paymentMethod.contains(query, ignoreCase = true)
        }
    }

    val matchedGroups = remember(groups, query) {
        if (query.isBlank()) emptyList()
        else groups.filter {
            it.name.contains(query, ignoreCase = true) ||
            it.type.contains(query, ignoreCase = true) ||
            it.members.any { m -> m.contains(query, ignoreCase = true) }
        }
    }

    val matchedGroupExpenses = remember(groups, query) {
        if (query.isBlank()) emptyList()
        else {
            val results = mutableListOf<Pair<com.finance.splitup.data.Group, com.finance.splitup.data.GroupExpense>>()
            groups.forEach { group ->
                group.expenses.forEach { ge ->
                    if (ge.title.contains(query, ignoreCase = true) ||
                        ge.category.contains(query, ignoreCase = true) ||
                        ge.paidBy.contains(query, ignoreCase = true)) {
                        results.add(group to ge)
                    }
                }
            }
            results
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text(stringResource(R.string.search_placeholder)) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester),
                        shape = RoundedCornerShape(16.dp),
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
                        ),
                        trailingIcon = if (query.isNotBlank()) {
                            {
                                IconButton(onClick = { query = "" }) {
                                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.search_clear))
                                }
                            }
                        } else null
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.search_back))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (query.isBlank()) {
                item {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (recentSearches.isNotEmpty()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(text = stringResource(R.string.search_recent), style = SplitUpType.CardTitle, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                                TextButton(
                                    onClick = {
                                        recentSearches = emptyList()
                                        prefs.edit().remove("recent_searched_queries").apply()
                                    },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(stringResource(R.string.search_clear_recent), style = SplitUpType.Caption, maxLines = 1, softWrap = false)
                                }
                            }
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                items(recentSearches) { recent ->
                                    FilterChip(
                                        selected = false,
                                        onClick = { query = recent },
                                        label = { Text(recent) },
                                        leadingIcon = { Icon(Icons.Rounded.History, contentDescription = null, modifier = Modifier.size(14.dp)) },
                                        shape = RoundedCornerShape(10.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(16.dp))
                        }

                        Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                            Text(stringResource(R.string.search_hint), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        }

                        // #47: the blank screen now offers example queries instead of a lone grey line.
                        Text(stringResource(R.string.search_try), style = SplitUpType.CardTitle, color = MaterialTheme.colorScheme.primary)
                        // Read before LazyRow: its content scope is not composable.
                        val exampleQueries = listOf(
                            stringResource(R.string.search_example_dinner),
                            stringResource(R.string.search_example_groceries),
                            stringResource(R.string.search_example_trip)
                        )
                        LazyRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(exampleQueries) { example ->
                                AssistChip(
                                    onClick = { query = example },
                                    label = { Text(example) },
                                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(14.dp)) },
                                    shape = RoundedCornerShape(10.dp)
                                )
                            }
                        }
                    }
                }
            } else {
                item {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        val filters = listOf("All", "Personal", "Groups", "Group expenses")
                        items(filters) { filter ->
                            FilterChip(
                                selected = resultFilter == filter,
                                onClick = { resultFilter = filter },
                                label = { Text(filterLabels[filter] ?: filter) },
                                shape = RoundedCornerShape(10.dp)
                            )
                        }
                    }
                }

                val showPersonal = resultFilter == "All" || resultFilter == "Personal"
                val showGroups = resultFilter == "All" || resultFilter == "Groups"
                val showShared = resultFilter == "All" || resultFilter == "Group expenses"

                val totalResults = (if (showPersonal) matchedPersonalExpenses.size else 0) +
                                   (if (showGroups) matchedGroups.size else 0) +
                                   (if (showShared) matchedGroupExpenses.size else 0)

                if (totalResults == 0) {
                    item {
                        com.finance.splitup.ui.components.EmptyStateComponent(
                            icon = Icons.Rounded.SearchOff,
                            title = stringResource(R.string.search_no_results),
                            description = stringResource(R.string.search_no_results_body, query)
                        )
                    }
                }

                if (showPersonal && matchedPersonalExpenses.isNotEmpty()) {
                    item {
                        Text(stringResource(R.string.search_personal_header, matchedPersonalExpenses.size), style = SplitUpType.CardTitle, color = MaterialTheme.colorScheme.primary)
                    }
                    items(matchedPersonalExpenses, key = { "per_${it.id}" }) { expense ->
                        Surface(
                            modifier = Modifier.animateItem().fillMaxWidth().clickable { onNavigateToEditExpense(expense.id) },
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    val catColor = getCategoryColor(expense.category)
                                    Surface(
                                        shape = CircleShape,
                                        color = catColor.copy(alpha = 0.22f),
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(imageVector = getCategoryIcon(expense.category), contentDescription = null, tint = catColor, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                    Column {
                                        Text(expense.title, style = SplitUpType.ItemTitleMedium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                        Text(
                                            stringResource(
                                                R.string.search_personal_row,
                                                com.finance.splitup.data.ExpenseCategories.getDisplayName(expense.category),
                                                com.finance.splitup.data.DateUtils.formatDisplayDate(expense.date, expense.updatedAt)
                                            ),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                Text(text = "$currencySymbol${com.finance.splitup.data.LocaleFormats.fixed2(expense.amount)}", style = SplitUpType.ItemTitle, color = if (expense.amount < 0) CrimsonDanger else MaterialTheme.colorScheme.onSurface)
                            }
                        }
                    }
                }

                if (showGroups && matchedGroups.isNotEmpty()) {
                    item {
                        Text(stringResource(R.string.search_groups_header, matchedGroups.size), style = SplitUpType.CardTitle, color = MaterialTheme.colorScheme.primary)
                    }
                    items(matchedGroups, key = { "grp_${it.id}" }) { group ->
                        Surface(
                            modifier = Modifier.animateItem().fillMaxWidth().clickable { onNavigateToGroupDetail(group.id) },
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(imageVector = Icons.Rounded.Groups, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                    Column {
                                        Text(group.name, style = SplitUpType.ItemTitleMedium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                        Text(
                                            stringResource(R.string.search_group_row, group.type, group.members.size),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.outline)
                            }
                        }
                    }
                }

                if (showShared && matchedGroupExpenses.isNotEmpty()) {
                    item {
                        Text(stringResource(R.string.search_group_expenses_header, matchedGroupExpenses.size), style = SplitUpType.CardTitle, color = MaterialTheme.colorScheme.primary)
                    }
                    items(matchedGroupExpenses, key = { "gexp_${it.first.id}_${it.second.id}" }) { (group, ge) ->
                        Surface(
                            modifier = Modifier.animateItem().fillMaxWidth().clickable { onNavigateToGroupDetail(group.id) },
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    val catColor = getCategoryColor(ge.category)
                                    Surface(
                                        shape = CircleShape,
                                        color = catColor.copy(alpha = 0.22f),
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(imageVector = getCategoryIcon(ge.category), contentDescription = null, tint = catColor, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            selfAwarePaymentTitle(ge.title, viewModel.currentUserName),
                                            style = SplitUpType.ItemTitleMedium,
                                            maxLines = 1,
                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                        )
                                        Text(
                                            stringResource(
                                                R.string.search_group_expense_row,
                                                group.name,
                                                if (isSelfDisplayName(ge.paidBy, viewModel.currentUserName, viewModel.currentUserEmail)) youLabel else ge.paidBy,
                                                com.finance.splitup.data.DateUtils.formatDisplayDate(ge.date)
                                            ),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                val gSym = Currencies.getSymbol(ge.currency)
                                Text(
                                    text = "$gSym${com.finance.splitup.data.LocaleFormats.fixed2(ge.amount)}",
                                    style = SplitUpType.ItemTitle,
                                    color = if (ge.amount < 0) CrimsonDanger else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.align(Alignment.Top),
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
