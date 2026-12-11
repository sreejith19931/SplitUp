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

private fun relativeTime(timestamp: Long): String? {
    if (timestamp <= 0L) return null
    val minutes = (System.currentTimeMillis() - timestamp).coerceAtLeast(0L) / 60_000L
    return when {
        minutes < 1L -> "Just now"
        minutes < 60L -> "$minutes min ago"
        minutes < 60L * 24L -> {
            val hours = minutes / 60L
            if (hours == 1L) "1 hour ago" else "$hours hours ago"
        }
        minutes < 60L * 24L * 7L -> {
            val days = minutes / (60L * 24L)
            if (days == 1L) "1 day ago" else "$days days ago"
        }
        else -> java.text.SimpleDateFormat("d MMM", java.util.Locale.getDefault())
            .format(java.util.Date(timestamp))
    }
}

internal fun alertsNeedingAttention(count: Int): String =
    if (count == 1) "1 item needs your attention" else "$count items need your attention"

internal fun clearAllConfirmTitle(count: Int): String =
    if (count == 1) "Clear this alert?" else "Clear all $count alerts?"

internal fun clearAllConfirmBody(pendingCount: Int): String = when {
    pendingCount == 1 -> "1 pending approval request will be declined. This cannot be undone."
    pendingCount > 1 -> "$pendingCount pending approval requests will be declined. This cannot be undone."
    else -> "This removes every alert from the list. Pending approval requests are not touched."
}

private enum class NotificationFilter(val label: String) {
    ALL("All"),
    APPROVALS("Approvals"),
    BALANCES("Balances"),
    BUDGETS("Budgets"),
    SUBSCRIPTIONS("Subscriptions")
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
    val parsedAlertItems = remember(groups, recurringExpenses, budgets, expenses, dismissedNotifications) {
        val list = mutableListOf<AlertItem>()
        groups.forEach { g ->
            val myBal = viewModel.getUserNetBalance(g)
            val key = "group_bal_${g.id}_${String.format(java.util.Locale.US, "%.2f", myBal)}"
            val sym = com.finance.splitup.data.Currencies.getSymbol(viewModel.defaultCurrency)
            // Recency of the balance is the newest change to the group or its
            // expenses, so the alert shows a real age instead of none.
            val lastActivity = maxOf(
                g.updatedAt,
                g.expenses.maxOfOrNull { it.updatedAt } ?: 0L
            )
            val ageLabel = relativeTime(lastActivity)
            if (myBal < -0.01) {
                val msg = "You owe $sym${String.format(java.util.Locale.US, "%.2f", -myBal)} in '${g.name}'."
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
                val msg = "You are owed $sym${String.format(java.util.Locale.US, "%.2f", myBal)} in '${g.name}'."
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
            val key = "recurring_${r.id}_${r.nextDueDate}"
            val actionText = if (isInc) "expected on" else "due on"
            val msg = "'${r.title}' (${com.finance.splitup.data.Currencies.getSymbol(r.currency)}${String.format(java.util.Locale.US, "%.2f", r.amount)}) $actionText ${r.nextDueDate}."
            if (!dismissedNotifications.contains(key)) {
                list.add(
                    AlertItem.Subscription(
                        key = key,
                        subscriptionId = r.id,
                        title = r.title,
                        isIncome = isInc,
                        message = msg,
                        timeLabel = "Due ${r.nextDueDate}"
                    )
                )
            }
        }
        budgets.forEach { (cat, limit) ->
            val spent = viewModel.getSpendingForCategory(cat)
            val spentRounded = String.format(java.util.Locale.US, "%.0f", spent)
            val key = "budget_${cat}_${limit.toInt()}_${spentRounded}"
            val sym = com.finance.splitup.data.Currencies.getSymbol(viewModel.defaultCurrency)
            val lastSpentAt = expenses.filter { it.category == cat }.maxOfOrNull { it.updatedAt } ?: 0L
            val ageLabel = relativeTime(lastSpentAt)
            if (spent >= limit && limit > 0) {
                val msg = "Limit $sym${limit.toInt()} reached ($sym${String.format(java.util.Locale.US, "%.2f", spent)} spent)."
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
                val msg = "At ${(spent / limit * 100).toInt()}% of $sym${limit.toInt()} limit."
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

    val filteredApprovalRequests = remember(pendingApprovalRequests, selectedFilter, viewModel.currentUserName, viewModel.currentUserEmail) {
        // Address-aware: a namesake's request to me must stay visible, and my
        // own outgoing request must not appear as one I can act on.
        val nonSelf = pendingApprovalRequests.filter { req ->
            viewModel.isApprovalActionableByMe(req)
        }
        if (selectedFilter == NotificationFilter.ALL || selectedFilter == NotificationFilter.APPROVALS) {
            nonSelf
        } else {
            emptyList()
        }
    }

    // Count only the requests this viewer can act on (the list hides the
    // viewer's own outgoing requests). A count from the unfiltered list made
    // "Approvals (1)" open an empty tab.
    val totalActiveAlertsCount = parsedAlertItems.size + filteredApprovalRequests.size
    val hasAnyAlerts = totalActiveAlertsCount > 0

    if (showClearAllConfirm) {
        val pendingCount = filteredApprovalRequests.size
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
                            filteredApprovalRequests.forEach { req ->
                                viewModel.rejectGroupRequest(req)
                            }
                            isClearingAll = false
                        }
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Clear all", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearAllConfirm = false }) { Text("Cancel") }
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
                        Text("Notifications Hub", style = SplitUpType.ScreenSubtitleStrong)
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
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", modifier = Modifier.size(18.dp))
                    }
                },
                actions = {
                    if (hasAnyAlerts) {
                        TextButton(onClick = { showClearAllConfirm = true }) {
                            Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Clear All", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                        }
                    } else if (dismissedNotifications.isNotEmpty()) {
                        TextButton(onClick = { viewModel.clearDismissedNotifications() }) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Reset Cleared", fontWeight = FontWeight.Bold)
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
                            else "All caught up! No active financial alerts.",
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
                                NotificationFilter.APPROVALS -> filteredApprovalRequests.size
                                NotificationFilter.BALANCES -> parsedAlertItems.filterIsInstance<AlertItem.GroupBalance>().size
                                NotificationFilter.BUDGETS -> parsedAlertItems.filterIsInstance<AlertItem.Budget>().size
                                NotificationFilter.SUBSCRIPTIONS -> parsedAlertItems.filterIsInstance<AlertItem.Subscription>().size
                            }
                            FilterChip(
                                selected = selectedFilter == filter,
                                onClick = { selectedFilter = filter },
                                label = {
                                    Text(
                                        "${filter.label} ($count)",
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
                    Text("Pending Group Requests (${filteredApprovalRequests.size})", style = SplitUpType.CardTitle, color = MaterialTheme.colorScheme.primary)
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
                                                "From ${req.requestedBy}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.75f)
                                            )
                                            relativeTime(req.timestamp)?.let { age ->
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
                                            req.requestType.replace("_", " "),
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onPrimary,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }

                                Text(
                                    "${req.requestedBy} requested ${req.requestType.lowercase().replace("_", " ")} in '${req.groupName}'. Tap to review and approve.",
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
                                                "Requested change",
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
                                        Text("Approve", fontWeight = FontWeight.Bold)
                                    }
                                    OutlinedButton(
                                        onClick = { viewModel.rejectGroupRequest(req) },
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = CrimsonDanger)
                                    ) {
                                        Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Decline", fontWeight = FontWeight.Bold)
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
                    Text("Active Alerts (${filteredAlertItems.size})", style = SplitUpType.CardTitle, color = MaterialTheme.colorScheme.onBackground)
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
                                                contentDescription = "Dismiss notification",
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
                                        Text(when (item) {
                                                is AlertItem.GroupBalance -> if (item.isOwed) "Owed Money • ${item.groupName}" else "Balance Owed • ${item.groupName}"
                                                is AlertItem.Budget -> if (item.isExceeded) "Budget Exceeded • ${item.category}" else "Budget Warning • ${item.category}"
                                                is AlertItem.Subscription -> if (item.isIncome) "Recurring Income • ${item.title}" else "Subscription Due • ${item.title}"
                                            }, style = SplitUpType.ItemTitle, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                                        contentDescription = "Dismiss",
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
                            Text("All Caught Up! ✨", style = SplitUpType.SectionTitle, color = MaterialTheme.colorScheme.onSurface)
                            Text(
                                if (selectedFilter == NotificationFilter.ALL)
                                    "No pending group approval requests, budget alerts, or upcoming subscription reminders."
                                else
                                    "No active alerts found in category '${selectedFilter.label}'.",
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
                                    Text("Reset Cleared Alerts", fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
