package com.finance.splitup.ui.screens

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForwardIos
import androidx.compose.material.icons.automirrored.rounded.CallMade
import androidx.compose.material.icons.automirrored.rounded.CallReceived
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.annotation.StringRes
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import com.finance.splitup.R
import com.finance.splitup.data.ApprovalChangeFormatter
import com.finance.splitup.ui.theme.CrimsonDanger
import com.finance.splitup.ui.theme.EmeraldSuccess
import com.finance.splitup.viewmodel.FinanceViewModel
import com.finance.splitup.viewmodel.approveGroupRequest
import com.finance.splitup.viewmodel.rejectGroupRequest
import com.finance.splitup.viewmodel.recordSettlementPayment
import com.finance.splitup.viewmodel.refreshGroupApprovalRequests
import com.finance.splitup.viewmodel.withdrawApprovalRequests
import com.finance.splitup.viewmodel.sendSampleApprovalRequest
import kotlinx.coroutines.launch
import com.finance.splitup.ui.theme.SplitUpType

private sealed class AlertItem {
    abstract val key: String
    abstract val categoryName: String
    abstract val message: String

    /** When the event behind this alert happened, already formatted. */
    abstract val timeLabel: String?

    data class GroupBalance(
        override val key: String,
        val groupId: String,
        val groupName: String,
        val amount: Double,
        val isOwed: Boolean,
        override val message: String,
        override val timeLabel: String? = null
    ) : AlertItem() {
        override val categoryName = "Balances"
    }

    data class Budget(
        override val key: String,
        val category: String,
        val isExceeded: Boolean,
        override val message: String,
        override val timeLabel: String? = null
    ) : AlertItem() {
        override val categoryName = "Budgets"
    }

    data class Subscription(
        override val key: String,
        val subscriptionId: String,
        val title: String,
        val isIncome: Boolean = false,
        override val message: String,
        override val timeLabel: String? = null
    ) : AlertItem() {
        override val categoryName = if (isIncome) "Income" else "Subscriptions"
    }
}

private fun relativeTime(timestamp: Long, context: android.content.Context): String? {
    if (timestamp <= 0L) return null
    val minutes = (System.currentTimeMillis() - timestamp).coerceAtLeast(0L) / 60_000L
    return when {
        minutes < 1L -> context.getString(R.string.notifications_time_just_now)
        minutes < 60L -> context.getString(R.string.notifications_time_minutes, minutes.toInt())
        minutes < 60L * 24L -> {
            val hours = minutes / 60L
            if (hours == 1L) context.getString(R.string.notifications_time_hour, 1)
            else context.getString(R.string.notifications_time_hours, hours.toInt())
        }
        minutes < 60L * 24L * 7L -> {
            val days = minutes / (60L * 24L)
            if (days == 1L) context.getString(R.string.notifications_time_day, 1)
            else context.getString(R.string.notifications_time_days, days.toInt())
        }
        // An older alert shows a real date in the device form.
        else -> com.finance.splitup.data.LocaleFormats.mediumDate(
            java.time.Instant.ofEpochMilli(timestamp).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
        )
    }
}

@Composable
internal fun alertsNeedingAttention(count: Int): String =
    pluralStringResource(R.plurals.notifications_alerts_attention, count, count)

@Composable
internal fun clearAllConfirmTitle(count: Int): String =
    pluralStringResource(R.plurals.notifications_clear_title, count, count)

@Composable
internal fun approvalRequestTypeLabel(type: String): String = when (type) {
    "EXPENSE_EDIT", "EXPENSE_ADD" -> stringResource(R.string.group_request_edit)
    "EXPENSE_DELETE" -> stringResource(R.string.group_request_delete)
    "SETTLEMENT_RECORD" -> stringResource(R.string.group_request_settlement)
    else -> stringResource(R.string.group_request_change)
}

@Composable
internal fun clearAllConfirmBody(pendingCount: Int): String =
    if (pendingCount > 0) {
        pluralStringResource(R.plurals.notifications_clear_body_pending, pendingCount, pendingCount)
    } else {
        stringResource(R.string.notifications_clear_body_no_pending)
    }

private enum class NotificationFilter(@StringRes val labelRes: Int) {
    ALL(R.string.notifications_filter_all),
    APPROVALS(R.string.notifications_filter_approvals),
    BALANCES(R.string.notifications_filter_balances),
    BUDGETS(R.string.notifications_filter_budgets),
    SUBSCRIPTIONS(R.string.notifications_filter_subscriptions)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationsScreen(
    viewModel: FinanceViewModel,
    onBack: () -> Unit,
    onNavigateToGroupDetail: (String, Int) -> Unit = { _, _ -> },
    onNavigateToSubscriptions: () -> Unit = {},
    onNavigateToInsights: () -> Unit = {},
    onNavigateToBudgets: () -> Unit = { onNavigateToInsights() },
    onNavigateToPersonalExpenses: (String?) -> Unit = {}
) {
    val groups by viewModel.groups.collectAsState()
    val recurringExpenses by viewModel.recurringExpenses.collectAsState()
    val budgets by viewModel.budgets.collectAsState()
    val expenses by viewModel.expenses.collectAsState()
    val dismissedNotifications by viewModel.dismissedNotifications.collectAsState()
    val pendingApprovalRequests by viewModel.pendingApprovalRequests.collectAsState()

    // The hub used to show only the cached list, so a request created on
    // another phone stayed invisible until that group page was opened. Pull
    // every group's approvals when the hub opens, so the tab count and the
    // cards match what the group page shows.
    LaunchedEffect(groups.map { it.id }) {
        groups.forEach { g -> viewModel.refreshGroupApprovalRequests(g.id) }
    }

    var isClearingAll by remember { mutableStateOf(false) }
    var showClearAllConfirm by remember { mutableStateOf(false) }
    var selectedFilter by remember { mutableStateOf(NotificationFilter.ALL) }
    val coroutineScope = rememberCoroutineScope()

    // NOTE: `viewModel` is deliberately NOT a key here — it is stable within
    // this screen, and using it as a remember key made every recomposition
    // re-parse all alerts (unstable identity). The data keys below cover all
    // inputs that can change the parsed list.
    val context = LocalContext.current
    // Read the message shapes once; the list builder below is not composable.
    val oweFormat = stringResource(R.string.notifications_owe_format)
    val owedFormat = stringResource(R.string.notifications_owed_format)
    val recurringDueFormat = stringResource(R.string.notifications_recurring_due_format)
    val recurringExpectedFormat = stringResource(R.string.notifications_recurring_expected_format)
    val budgetReachedFormat = stringResource(R.string.notifications_budget_reached_format)
    val budgetPercentFormat = stringResource(R.string.notifications_budget_percent_format)
    val dueOnFormat = stringResource(R.string.notifications_due_on)

    val parsedAlertItems = remember(
        groups, recurringExpenses, budgets, expenses, dismissedNotifications,
        oweFormat, owedFormat, recurringDueFormat, recurringExpectedFormat,
        budgetReachedFormat, budgetPercentFormat, dueOnFormat
    ) {
        val list = mutableListOf<AlertItem>()
        groups.forEach { g ->
            val myBal = viewModel.getUserNetBalance(g, viewModel.defaultCurrency)
            // The key must not follow the language, or a language change would
            // make every dismissed alert come back.
            val key = groupBalanceAlertKey(g.id, myBal)
            val sym = com.finance.splitup.data.Currencies.getSymbol(viewModel.defaultCurrency)
            // Recency of the balance is the newest change to the group or its
            // expenses, so the alert shows a real age instead of none.
            val lastActivity = maxOf(
                g.updatedAt,
                g.expenses.maxOfOrNull { it.updatedAt } ?: 0L
            )
            val ageLabel = relativeTime(lastActivity, context)
            if (myBal < -0.01) {
                val msg = String.format(oweFormat, sym, com.finance.splitup.data.LocaleFormats.fixed2(-myBal), g.name)
                if (!dismissedNotifications.contains(key)) {
                    list.add(
                        AlertItem.GroupBalance(
                            key = key,
                            groupId = g.id,
                            groupName = g.name,
                            amount = -myBal,
                            isOwed = false,
                            message = msg,
                            timeLabel = ageLabel
                        )
                    )
                }
            } else if (myBal > 0.01) {
                val msg = String.format(owedFormat, sym, com.finance.splitup.data.LocaleFormats.fixed2(myBal), g.name)
                if (!dismissedNotifications.contains(key)) {
                    list.add(
                        AlertItem.GroupBalance(
                            key = key,
                            groupId = g.id,
                            groupName = g.name,
                            amount = myBal,
                            isOwed = true,
                            message = msg,
                            timeLabel = ageLabel
                        )
                    )
                }
            }
        }
        recurringExpenses.forEach { r ->
            val isInc = r.isIncome || r.category == com.finance.splitup.data.ExpenseCategories.INCOME
            // Key includes the due date: dismissing one cycle's reminder must
            // not silence the next cycle's reminder for the same item.
            val key = recurringAlertKey(r.id, r.nextDueDate)
            // The stored date is a fixed form; the screen shows the device form.
            val dueText = com.finance.splitup.data.DateUtils.formatDisplayDate(r.nextDueDate)
            val msg = String.format(
                if (isInc) recurringExpectedFormat else recurringDueFormat,
                r.title,
                com.finance.splitup.data.Currencies.getSymbol(r.currency),
                com.finance.splitup.data.LocaleFormats.fixed2(r.amount),
                dueText
            )
            if (!dismissedNotifications.contains(key)) {
                list.add(
                    AlertItem.Subscription(
                        key = key,
                        subscriptionId = r.id,
                        title = r.title,
                        isIncome = isInc,
                        message = msg,
                        timeLabel = String.format(dueOnFormat, dueText)
                    )
                )
            }
        }
        budgets.forEach { (cat, limit) ->
            val spent = viewModel.getSpendingForCategory(cat)
            val key = budgetAlertKey(cat, limit, spent)
            val sym = com.finance.splitup.data.Currencies.getSymbol(viewModel.defaultCurrency)
            val lastSpentAt = expenses.filter { it.category == cat }.maxOfOrNull { it.updatedAt } ?: 0L
            val ageLabel = relativeTime(lastSpentAt, context)
            if (spent >= limit && limit > 0) {
                val msg = String.format(
                    budgetReachedFormat,
                    sym,
                    com.finance.splitup.data.LocaleFormats.fixed0(limit),
                    com.finance.splitup.data.LocaleFormats.fixed2(spent)
                )
                if (!dismissedNotifications.contains(key)) {
                    list.add(
                        AlertItem.Budget(
                            key = key,
                            category = cat,
                            isExceeded = true,
                            message = msg,
                            timeLabel = ageLabel
                        )
                    )
                }
            } else if (spent >= limit * 0.8 && limit > 0) {
                val msg = String.format(
                    budgetPercentFormat,
                    (spent / limit * 100).toInt(),
                    sym,
                    com.finance.splitup.data.LocaleFormats.fixed0(limit)
                )
                if (!dismissedNotifications.contains(key)) {
                    list.add(
                        AlertItem.Budget(
                            key = key,
                            category = cat,
                            isExceeded = false,
                            message = msg,
                            timeLabel = ageLabel
                        )
                    )
                }
            }
        }
        list
    }

    val filteredAlertItems = remember(parsedAlertItems, selectedFilter) {
        when (selectedFilter) {
            NotificationFilter.ALL -> parsedAlertItems
            NotificationFilter.BALANCES -> parsedAlertItems.filterIsInstance<AlertItem.GroupBalance>()
            NotificationFilter.BUDGETS -> parsedAlertItems.filterIsInstance<AlertItem.Budget>()
            NotificationFilter.SUBSCRIPTIONS -> parsedAlertItems.filterIsInstance<AlertItem.Subscription>()
            NotificationFilter.APPROVALS -> emptyList()
        }
    }

    // Address-aware: a namesake's request to me must stay visible, and my
    // own outgoing request must not appear as one I can act on.
    val actionableApprovals = remember(pendingApprovalRequests, viewModel.currentUserName, viewModel.currentUserEmail) {
        pendingApprovalRequests.filter { req ->
            viewModel.isApprovalActionableByMe(req)
        }
    }

    val filteredApprovalRequests = remember(actionableApprovals, selectedFilter) {
        if (selectedFilter == NotificationFilter.ALL || selectedFilter == NotificationFilter.APPROVALS) {
            actionableApprovals
        } else {
            emptyList()
        }
    }

    // Totals always come from the UNFILTERED lists. Counting the filtered list
    // made the chip counts shrink to 0 (and, when the selected category was
    // empty, hid the filter row entirely so the user could not switch back).
    val totalActiveAlertsCount = parsedAlertItems.size + actionableApprovals.size
    val hasAnyAlerts = totalActiveAlertsCount > 0

    if (showClearAllConfirm) {
        val pendingCount = actionableApprovals.size
        AlertDialog(
            onDismissRequest = { showClearAllConfirm = false },
            icon = { Icon(Icons.Rounded.DeleteSweep, contentDescription = null) },
            title = {
                Text(
                    clearAllConfirmTitle(totalActiveAlertsCount),
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(clearAllConfirmBody(pendingCount))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearAllConfirm = false
                        coroutineScope.launch {
                            isClearingAll = true
                            kotlinx.coroutines.delay(300L)
                            if (parsedAlertItems.isNotEmpty()) {
                                viewModel.dismissNotifications(parsedAlertItems.map { it.key })
                            }
                            // Clear EVERY actionable approval request, not only
                            // the ones visible under the current filter chip.
                            actionableApprovals.forEach { req ->
                                viewModel.rejectGroupRequest(req)
                            }
                            isClearingAll = false
                        }
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.notifications_clear_all_short), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearAllConfirm = false }) {
                    Text(stringResource(R.string.notifications_cancel))
                }
            }
        )
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.systemBars,
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(stringResource(R.string.notifications_title), style = SplitUpType.ScreenSubtitleStrong)
                        if (hasAnyAlerts) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Text("$totalActiveAlertsCount", modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = SplitUpType.ChipLabel, color = MaterialTheme.colorScheme.onPrimaryContainer)
                            }
                        }
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .padding(8.dp)
                            .size(36.dp)
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), CircleShape)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.group_back),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                },
                actions = {
                    if (hasAnyAlerts) {
                        TextButton(onClick = { showClearAllConfirm = true }) {
                            Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                stringResource(R.string.notifications_clear_all),
                                color = MaterialTheme.colorScheme.error,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    } else if (dismissedNotifications.isNotEmpty()) {
                        TextButton(onClick = { viewModel.clearDismissedNotifications() }) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.notifications_reset_cleared), fontWeight = FontWeight.Bold)
                        }
                    }
                },
                windowInsets = WindowInsets.statusBars,
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())
        ) {
            // Compact summary row (the title and count already live in the top bar).
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            if (hasAnyAlerts) Icons.Rounded.NotificationsActive else Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = if (hasAnyAlerts) MaterialTheme.colorScheme.primary else EmeraldSuccess,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            if (hasAnyAlerts) alertsNeedingAttention(totalActiveAlertsCount)
                            else stringResource(R.string.notifications_none_active),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }



            // Category Filter Chips
            if (hasAnyAlerts) {
                item {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(vertical = 4.dp)
                    ) {
                        items(NotificationFilter.entries.toTypedArray()) { filter ->
                            val count = when (filter) {
                                NotificationFilter.ALL -> totalActiveAlertsCount
                                NotificationFilter.APPROVALS -> actionableApprovals.size
                                NotificationFilter.BALANCES -> parsedAlertItems.filterIsInstance<AlertItem.GroupBalance>().size
                                NotificationFilter.BUDGETS -> parsedAlertItems.filterIsInstance<AlertItem.Budget>().size
                                NotificationFilter.SUBSCRIPTIONS -> parsedAlertItems.filterIsInstance<AlertItem.Subscription>().size
                            }
                            FilterChip(
                                selected = selectedFilter == filter,
                                onClick = { selectedFilter = filter },
                                label = {
                                    Text(
                                        stringResource(
                                            R.string.notifications_filter_chip,
                                            stringResource(filter.labelRes),
                                            count
                                        ),
                                        fontWeight = if (selectedFilter == filter) FontWeight.Bold else FontWeight.Medium
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                shape = RoundedCornerShape(20.dp)
                            )
                        }
                    }
                }
            }

            // Section: Pending Group Approval Requests
            if (filteredApprovalRequests.isNotEmpty()) {
                item {
                    Text(
                        stringResource(R.string.notifications_pending_title, filteredApprovalRequests.size),
                        style = SplitUpType.CardTitle,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                items(filteredApprovalRequests, key = { "req_${it.id}" }) { req ->
                    AnimatedVisibility(
                        modifier = Modifier.animateItem(),
                        visible = !isClearingAll,
                        exit = slideOutHorizontally(targetOffsetX = { it }, animationSpec = tween(300)) + fadeOut(animationSpec = tween(300))
                    ) {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onNavigateToGroupDetail(req.groupId, 1) },
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.9f)),
                            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Surface(
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(34.dp)
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Text(req.requestedBy.take(1).uppercase(), style = SplitUpType.ItemTitle, color = MaterialTheme.colorScheme.onPrimary)
                                            }
                                        }
                                        Column {
                                            Text(req.groupName, style = SplitUpType.RowTitle, color = MaterialTheme.colorScheme.onTertiaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(
                                                stringResource(R.string.notifications_from, req.requestedBy),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.75f)
                                            )
                                            relativeTime(req.timestamp, context)?.let { age ->
                                                Text(
                                                    age,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.65f)
                                                )
                                            }
                                        }
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.primary
                                    ) {
                                        Text(
                                            approvalRequestTypeLabel(req.requestType),
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onPrimary,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }

                                Text(
                                    stringResource(
                                        R.string.notifications_request_message,
                                        req.requestedBy,
                                        approvalRequestTypeLabel(req.requestType),
                                        req.groupName
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.95f)
                                )

                                // Exact change details: proposed value vs current value
                                val changeLines = ApprovalChangeFormatter.changeLines(
                                    req,
                                    groups.find { it.id == req.groupId }
                                )
                                if (changeLines.isNotEmpty()) {
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.35f),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                stringResource(R.string.notifications_requested_change),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onTertiaryContainer
                                            )
                                            changeLines.forEach { line ->
                                                Text(
                                                    "• $line",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.95f)
                                                )
                                            }
                                        }
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Button(
                                        onClick = { viewModel.approveGroupRequest(req) },
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldSuccess, contentColor = Color.White)
                                    ) {
                                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(stringResource(R.string.notifications_approve), fontWeight = FontWeight.Bold)
                                    }
                                    OutlinedButton(
                                        onClick = { viewModel.rejectGroupRequest(req) },
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = CrimsonDanger)
                                    ) {
                                        Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(stringResource(R.string.notifications_decline), fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Section: Active Alerts
            if (filteredAlertItems.isNotEmpty()) {
                item {
                    Text(
                        stringResource(R.string.notifications_active_title, filteredAlertItems.size),
                        style = SplitUpType.CardTitle,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }

                items(filteredAlertItems, key = { it.key }) { item ->
                    AnimatedVisibility(
                        modifier = Modifier.animateItem(),
                        visible = !isClearingAll,
                        exit = slideOutHorizontally(targetOffsetX = { it }, animationSpec = tween(300)) + fadeOut(animationSpec = tween(300))
                    ) {
                        // Swipe right-to-left to dismiss, same action as the X button.
                        val swipeState = rememberSwipeToDismissBoxState()
                        LaunchedEffect(swipeState.targetValue) {
                            if (swipeState.targetValue == SwipeToDismissBoxValue.EndToStart) {
                                viewModel.dismissNotifications(listOf(item.key))
                            }
                        }
                        SwipeToDismissBox(
                            state = swipeState,
                            enableDismissFromStartToEnd = false,
                            backgroundContent = {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = 8.dp, vertical = 2.dp),
                                    contentAlignment = Alignment.CenterEnd
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(18.dp),
                                        color = MaterialTheme.colorScheme.errorContainer
                                    ) {
                                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.CenterEnd) {
                                            Icon(
                                                Icons.Rounded.DeleteOutline,
                                                contentDescription = stringResource(R.string.notifications_dismiss_notification),
                                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                                modifier = Modifier.padding(end = 20.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        ) {
                        val onClickCard: () -> Unit = {
                            when (item) {
                                is AlertItem.GroupBalance -> onNavigateToGroupDetail(item.groupId, 0)
                                is AlertItem.Budget -> onNavigateToBudgets()
                                is AlertItem.Subscription -> if (item.isIncome) onNavigateToPersonalExpenses(null) else onNavigateToSubscriptions()
                            }
                        }

                        val icon = when (item) {
                            is AlertItem.GroupBalance -> if (item.isOwed) Icons.AutoMirrored.Rounded.CallReceived else Icons.AutoMirrored.Rounded.CallMade
                            is AlertItem.Budget -> if (item.isExceeded) Icons.Rounded.Warning else Icons.Rounded.PieChart
                            is AlertItem.Subscription -> if (item.isIncome) Icons.AutoMirrored.Rounded.CallReceived else Icons.Rounded.CalendarToday
                        }

                        val iconContainerColor = when (item) {
                            is AlertItem.GroupBalance -> if (item.isOwed) EmeraldSuccess.copy(alpha = 0.15f) else CrimsonDanger.copy(alpha = 0.15f)
                            is AlertItem.Budget -> if (item.isExceeded) CrimsonDanger.copy(alpha = 0.15f) else MaterialTheme.colorScheme.primaryContainer
                            is AlertItem.Subscription -> if (item.isIncome) EmeraldSuccess.copy(alpha = 0.15f) else MaterialTheme.colorScheme.tertiaryContainer
                        }

                        val iconColor = when (item) {
                            is AlertItem.GroupBalance -> if (item.isOwed) EmeraldSuccess else CrimsonDanger
                            is AlertItem.Budget -> if (item.isExceeded) CrimsonDanger else MaterialTheme.colorScheme.primary
                            is AlertItem.Subscription -> if (item.isIncome) EmeraldSuccess else MaterialTheme.colorScheme.tertiary
                        }

                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onClickCard),
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = iconContainerColor,
                                    modifier = Modifier.size(46.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(icon, contentDescription = null, tint = iconColor, modifier = Modifier.size(22.dp))
                                    }
                                }

                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            when (item) {
                                                is AlertItem.GroupBalance -> stringResource(
                                                    if (item.isOwed) R.string.notifications_title_owed_money else R.string.notifications_title_balance_owed,
                                                    item.groupName
                                                )
                                                is AlertItem.Budget -> stringResource(
                                                    if (item.isExceeded) R.string.notifications_title_budget_exceeded else R.string.notifications_title_budget_warning,
                                                    item.category
                                                )
                                                is AlertItem.Subscription -> stringResource(
                                                    if (item.isIncome) R.string.notifications_title_recurring_income else R.string.notifications_title_subscription_due,
                                                    item.title
                                                )
                                            },
                                            style = SplitUpType.ItemTitle,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        item.message,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    item.timeLabel?.let { label ->
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            label,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                                        )
                                    }
                                }

                                IconButton(
                                    onClick = { viewModel.dismissNotifications(listOf(item.key)) },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.Close,
                                        contentDescription = stringResource(R.string.notifications_dismiss),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                        }
                    }
                }
            }

            // Empty State Card
            if (filteredAlertItems.isEmpty() && filteredApprovalRequests.isEmpty()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(36.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = EmeraldSuccess.copy(alpha = 0.15f),
                                modifier = Modifier.size(72.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        Icons.Rounded.CheckCircle,
                                        contentDescription = null,
                                        tint = EmeraldSuccess,
                                        modifier = Modifier.size(40.dp)
                                    )
                                }
                            }
                            Text(stringResource(R.string.notifications_empty_title), style = SplitUpType.SectionTitle, color = MaterialTheme.colorScheme.onSurface)
                            Text(
                                if (selectedFilter == NotificationFilter.ALL)
                                    stringResource(R.string.notifications_empty_body)
                                else
                                    stringResource(
                                        R.string.notifications_empty_category,
                                        stringResource(selectedFilter.labelRes)
                                    ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )

                            if (dismissedNotifications.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(4.dp))
                                OutlinedButton(
                                    onClick = { viewModel.clearDismissedNotifications() },
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(stringResource(R.string.notifications_reset_cleared_alerts), fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
