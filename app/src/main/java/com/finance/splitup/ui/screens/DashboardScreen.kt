package com.finance.splitup.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.activity.compose.rememberLauncherForActivityResult
import com.finance.splitup.ui.components.tourTarget
import com.finance.splitup.ui.components.TourHighlightArea
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.res.stringResource
import com.finance.splitup.R
import com.finance.splitup.data.Currencies
import com.finance.splitup.data.Expense
import com.finance.splitup.data.ExpenseCategories
import com.finance.splitup.ui.components.LogoStyle
import com.finance.splitup.ui.components.SplitUpLogo
import com.finance.splitup.ui.theme.*
import com.finance.splitup.viewmodel.FinanceViewModel
import com.finance.splitup.viewmodel.approveGroupRequest
import com.finance.splitup.viewmodel.rejectGroupRequest
import com.finance.splitup.viewmodel.recordSettlementPayment
import com.finance.splitup.viewmodel.refreshGroupApprovalRequests
import com.finance.splitup.viewmodel.withdrawApprovalRequests
import com.finance.splitup.viewmodel.sendSampleApprovalRequest
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import com.finance.splitup.ui.theme.SplitUpType

/** The stored filter value stays English; the chip shows the device language. */
@Composable
private fun dateRangeLabel(range: String): String = when (range) {
    "This Month" -> stringResource(R.string.dashboard_range_this_month)
    "Last 30 Days" -> stringResource(R.string.dashboard_range_last_30_days)
    "This Year" -> stringResource(R.string.dashboard_range_this_year)
    else -> stringResource(R.string.dashboard_range_all)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    viewModel: FinanceViewModel,
    onNavigateToAddExpense: (Boolean) -> Unit = {},
    onNavigateToEditExpense: (String) -> Unit = {},
    onNavigateToPersonalExpenses: (String?) -> Unit = {},
    onNavigateToGroups: () -> Unit = {},
    onNavigateToGroupDetail: (String, Int) -> Unit = { _, _ -> },
    onNavigateToScanner: () -> Unit = {},
    onNavigateToCreateGroup: () -> Unit = {},
    onNavigateToGlobalSearch: () -> Unit = {},
    onNavigateToAddGroupExpense: (String) -> Unit = {},
    onNavigateToInsights: () -> Unit = {},
    onNavigateToSubscriptions: () -> Unit = {},
    onNavigateToNotifications: () -> Unit = {},
    onNavigateToBudgets: () -> Unit = {},
    onNavigateToPaymentReview: () -> Unit = {}
) {
    val handoffShown = com.finance.splitup.ui.components.LaunchHandoffTarget.handoffShown
    // Keep Room queries and dashboard data work off the launch frames.
    val expenses: List<com.finance.splitup.data.Expense> = if (handoffShown) {
        val state by viewModel.expenses.collectAsState()
        state
    } else emptyList()
    val pendingPayments: List<com.finance.splitup.data.PendingPayment> = if (handoffShown) {
        val state by viewModel.pendingPayments.collectAsState()
        state
    } else emptyList()
    val budgets: Map<String, Double> = if (handoffShown) {
        val state by viewModel.budgets.collectAsState()
        state
    } else emptyMap()
    val groups: List<com.finance.splitup.data.Group> = if (handoffShown) {
        val state by viewModel.groups.collectAsState()
        state
    } else emptyList()
    val recurringExpenses: List<com.finance.splitup.data.db.RecurringExpenseEntity> = if (handoffShown) {
        val state by viewModel.recurringExpenses.collectAsState()
        state
    } else emptyList()

    // Sort by real activity, not IDs: expense ids are random UUIDs, so an
    // id-based order reshuffled groups on every edit.
    val sortedGroups = remember(groups) {
        groups.sortedByDescending { group ->
            val latestExpenseDate = group.expenses.maxOfOrNull { exp ->
                runCatching {
                    java.time.LocalDateTime.parse(exp.date, java.time.format.DateTimeFormatter.ofPattern("MMM dd, yyyy, h:mm a", java.util.Locale.US))
                        .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
                }.getOrElse { 0L }
            } ?: 0L
            maxOf(group.updatedAt, latestExpenseDate)
        }
    }

    var isBalanceHidden by rememberSaveable { mutableStateOf(false) }

    var selectedDashboardCategory by remember { mutableStateOf("All") }
    val groupedExpenseEntries = remember(expenses, selectedDashboardCategory) {
        val filtered = if (selectedDashboardCategory == "All") expenses else expenses.filter { it.category.equals(selectedDashboardCategory, ignoreCase = true) }
        filtered.groupBy { com.finance.splitup.data.DateUtils.formatDisplayDate(it.date, it.updatedAt) }
            .entries.sortedByDescending { (_, group) ->
                com.finance.splitup.data.DateUtils.parseExpenseDate(group.first().date, group.first().updatedAt)
            }
            .map { (date, list) -> date to list.sortedByDescending { com.finance.splitup.data.DateUtils.parseExpenseDate(it.date, it.updatedAt) } }
    }

    val currencySymbol = Currencies.getSymbol(viewModel.defaultCurrency)
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var notificationsGranted by remember {
        mutableStateOf(
            android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU ||
                androidx.core.content.ContextCompat.checkSelfPermission(
                    context,
                    android.Manifest.permission.POST_NOTIFICATIONS
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted -> notificationsGranted = granted }

    // Finding #8: never block the first launch with the system permission
    // sheet. Show a short, theme-following reason once there is data to alert
    // about, and ask for the permission only when the user chooses to.
    var notificationRationaleDismissed by rememberSaveable { mutableStateOf(false) }

    var isRefreshing by remember { mutableStateOf(false) }
    var isFabExpanded by remember { mutableStateOf(false) }
    var showGroupPickerForExpense by remember { mutableStateOf(false) }
    var showNotificationsSheet by remember { mutableStateOf(false) }

    val dismissedNotifications: Set<String> = if (handoffShown) {
        val state by viewModel.dismissedNotifications.collectAsState()
        state
    } else emptySet()

    // The texts come from resources; the remember block only fills them in.
    val msgOwe = stringResource(R.string.dashboard_owe_in_group)
    val msgOwed = stringResource(R.string.dashboard_owed_in_group)
    val msgUpcomingIncome = stringResource(R.string.dashboard_recurring_income_msg)
    val msgUpcomingBill = stringResource(R.string.dashboard_recurring_bill_msg)
    val msgBudgetExceeded = stringResource(R.string.dashboard_budget_exceeded)
    val msgBudgetAlert = stringResource(R.string.dashboard_budget_alert)

    val activeNotificationItems = remember(
        groups, recurringExpenses, budgets, viewModel, dismissedNotifications,
        msgOwe, msgOwed, msgUpcomingIncome, msgUpcomingBill, msgBudgetExceeded, msgBudgetAlert
    ) {
        val list = mutableListOf<Pair<String, String>>()
        groups.forEach { g ->
            val myBal = viewModel.getUserNetBalance(g, viewModel.defaultCurrency)
            val key = groupBalanceAlertKey(g.id, myBal)
            val sym = Currencies.getSymbol(viewModel.defaultCurrency)
            if (myBal < -0.01) {
                val msg = String.format(
                    java.util.Locale.getDefault(), msgOwe, sym,
                    com.finance.splitup.data.LocaleFormats.fixed2(-myBal), g.name
                )
                if (!dismissedNotifications.contains(key)) list.add(key to msg)
            } else if (myBal > 0.01) {
                val msg = String.format(
                    java.util.Locale.getDefault(), msgOwed, sym,
                    com.finance.splitup.data.LocaleFormats.fixed2(myBal), g.name
                )
                if (!dismissedNotifications.contains(key)) list.add(key to msg)
            }
        }
        recurringExpenses.forEach { r ->
            val isInc = r.isIncome || r.category == ExpenseCategories.INCOME
            val key = recurringAlertKey(r.id, r.nextDueDate)
            val template = if (isInc) msgUpcomingIncome else msgUpcomingBill
            // The stored date and the raw amount used to show as they are.
            val msg = String.format(
                java.util.Locale.getDefault(), template, r.title,
                Currencies.getSymbol(r.currency),
                com.finance.splitup.data.LocaleFormats.fixed2(r.amount),
                com.finance.splitup.data.DateUtils.formatDisplayDate(r.nextDueDate)
            )
            if (!dismissedNotifications.contains(key)) list.add(key to msg)
        }
        budgets.forEach { (cat, limit) ->
            val spent = viewModel.getSpendingForCategory(cat)
            val key = budgetAlertKey(cat, limit, spent)
            val sym = Currencies.getSymbol(viewModel.defaultCurrency)
            if (limit > 0 && spent >= limit) {
                val msg = String.format(
                    java.util.Locale.getDefault(), msgBudgetExceeded, cat, sym,
                    com.finance.splitup.data.LocaleFormats.fixed0(limit), sym,
                    com.finance.splitup.data.LocaleFormats.fixed2(spent)
                )
                if (!dismissedNotifications.contains(key)) list.add(key to msg)
            } else if (limit > 0 && spent >= limit * 0.8) {
                val percent = ((spent / limit) * 100).toInt()
                val msg = String.format(
                    java.util.Locale.getDefault(), msgBudgetAlert, cat, percent, sym,
                    com.finance.splitup.data.LocaleFormats.fixed0(limit)
                )
                if (!dismissedNotifications.contains(key)) list.add(key to msg)
            }
        }
        list
    }

    val pendingApprovalRequests: List<com.finance.splitup.data.db.GroupApprovalRequestEntity> = if (handoffShown) {
        val state by viewModel.pendingApprovalRequests.collectAsState()
        state
    } else emptyList()
    val notificationCount = activeNotificationItems.size + pendingApprovalRequests.size

    val currentUser = remember {
        try { com.google.firebase.auth.FirebaseAuth.getInstance().currentUser } catch (_: Exception) { null }
    }
    val userEmail = currentUser?.email
    val accountName = currentUser?.displayName?.ifBlank { null }
        ?: userEmail?.substringBefore("@")?.replaceFirstChar { it.uppercase() }
    // Greetings address the signed-in user by first name (viewer-local only —
    // this is the one surface where seeing your own name is intended).
    // Finding #14: a stranger is never called "Friend".
    val greetingAnonymous = stringResource(R.string.dashboard_greeting_welcome)
    val greetingTemplates = listOf(
        stringResource(R.string.dashboard_greeting_welcome_back),
        stringResource(R.string.dashboard_greeting_hi),
        stringResource(R.string.dashboard_greeting_great),
        stringResource(R.string.dashboard_greeting_good_day),
        stringResource(R.string.dashboard_greeting_hello)
    )
    val greetings = remember(accountName, greetingAnonymous, greetingTemplates) {
        val greetingName = accountName?.substringBefore(" ")
        if (greetingName.isNullOrBlank()) {
            listOf(greetingAnonymous)
        } else {
            greetingTemplates.map { String.format(java.util.Locale.getDefault(), it, greetingName) }
        }
    }
    val selectedGreeting = remember(accountName, greetings) { greetings.random() }

    var displayedGreeting by remember { mutableStateOf("") }
    LaunchedEffect(selectedGreeting, handoffShown) {
        if (!handoffShown) {
            displayedGreeting = selectedGreeting
            return@LaunchedEffect
        }
        displayedGreeting = ""
        for (i in selectedGreeting.indices) {
            displayedGreeting = selectedGreeting.substring(0, i + 1)
            kotlinx.coroutines.delay(40L)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        val networkObserver = remember(context) { com.finance.splitup.data.NetworkConnectivityObserver(context) }
                        val isOnline by networkObserver.isOnline.collectAsState(initial = true)
                        Column(
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            horizontalAlignment = Alignment.Start,
                            modifier = Modifier.padding(bottom = 6.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SplitUpLogo(
                                    modifier = Modifier.onGloballyPositioned { coords ->
                                        val b = coords.boundsInRoot()
                                        com.finance.splitup.ui.components.LaunchHandoffTarget.headerBounds = b
                                    },
                                    size = 24.dp,
                                    style = LogoStyle.REFINED_CARD_SPLITUP
                                )
                                // Finding #13: the alpha badge belongs in test builds only.
                                if (com.finance.splitup.BuildConfig.DEBUG) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.tertiaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                                    ) {
                                        Text(
                                            text = stringResource(R.string.dashboard_badge_alpha),
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.ExtraBold
                                        )
                                    }
                                }
                                if (!isOnline) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.errorContainer,
                                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(Icons.Rounded.CloudOff, contentDescription = null, modifier = Modifier.size(12.dp))
                                            Text(stringResource(R.string.dashboard_offline), style = SplitUpType.MicroLabel)
                                        }
                                    }
                                }
                            }
                            Text(
                                text = displayedGreeting,
                                style = SplitUpType.RowTitle,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                        }
                    },
                    actions = {
                        BadgedBox(
                            badge = {
                                if (notificationCount > 0) {
                                    Badge {
                                        Text("$notificationCount")
                                    }
                                }
                            }
                        ) {
                            IconButton(onClick = onNavigateToNotifications) {
                                Icon(Icons.Rounded.Notifications, contentDescription = stringResource(R.string.dashboard_cd_notifications), tint = MaterialTheme.colorScheme.onSurface)
                            }
                        }
                        IconButton(onClick = onNavigateToGlobalSearch) {
                            Icon(Icons.Rounded.Search, contentDescription = stringResource(R.string.dashboard_cd_search), tint = MaterialTheme.colorScheme.onSurface)
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
                )
            }
        ) { innerPadding ->
            if (!handoffShown) {
                Box(modifier = Modifier.fillMaxSize().padding(innerPadding))
            } else {
            PullToRefreshBox(
                isRefreshing = isRefreshing,
                onRefresh = {
                    coroutineScope.launch {
                        isRefreshing = true
                        viewModel.refreshData()
                        kotlinx.coroutines.delay(600)
                        isRefreshing = false
                    }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                val syncStatus by com.finance.splitup.data.CloudSyncManager.syncStatus.collectAsState()
                val displayedExpenses = remember(expenses, selectedDashboardCategory) {
                    val filtered = if (selectedDashboardCategory == "All") expenses else expenses.filter { it.category.equals(selectedDashboardCategory, ignoreCase = true) }
                    filtered.take(3)
                }
                // Finding #12: an empty analytics card is a tall blank slab.
                val selectedRangeForAnalytics by viewModel.selectedDashboardDateRange.collectAsState()
                val rangeFilteredExpenses = remember(expenses, selectedRangeForAnalytics) {
                    expenses.filter { com.finance.splitup.data.DateUtils.matchesDateRange(it.date, it.updatedAt, selectedRangeForAnalytics) }
                }
                val cardDashboardState by viewModel.dashboardUiState.collectAsState()
                val hasRealTransactions = (cardDashboardState as? com.finance.splitup.ui.state.DashboardUiState.Success)?.data?.hasRealTransactions == true

                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    // Finding #12: keep the last rows clear of the floating action button.
                    contentPadding = PaddingValues(bottom = 96.dp)
                ) {
                    if (syncStatus == com.finance.splitup.data.SyncStatus.ERROR || currentUser == null) {
                        item {
                                            // Finding #13: a neutral banner, not a green status pill.
                                            Surface(
                                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                                shape = RoundedCornerShape(12.dp),
                                                color = MaterialTheme.colorScheme.surfaceVariant
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    Icon(
                                                        Icons.Rounded.CloudOff,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(18.dp),
                                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                    Text(
                                                        text = stringResource(R.string.dashboard_offline_mode),
                                                        style = MaterialTheme.typography.bodySmall,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                        }
                    }

                    // Finding #8: the reason comes after the first real event,
                    // not in front of an empty screen.
                    if (!notificationsGranted && !notificationRationaleDismissed &&
                        (expenses.isNotEmpty() || groups.isNotEmpty())
                    ) {
                        item {
                            Surface(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.NotificationsActive,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = stringResource(R.string.dashboard_alerts_prompt),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Button(
                                            onClick = {
                                                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                                                    permissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                                                } else {
                                                    notificationRationaleDismissed = true
                                                }
                                            },
                                            shape = RoundedCornerShape(10.dp),
                                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                                        ) { Text(stringResource(R.string.dashboard_turn_on), maxLines = 1) }
                                        TextButton(
                                            onClick = { notificationRationaleDismissed = true },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                                        ) { Text(stringResource(R.string.dashboard_not_now), maxLines = 1) }
                                    }
                                }
                            }
                        }
                    }

                    // Gap #36: a first run with no data must say what to do.
                    if (expenses.isEmpty() && groups.isEmpty()) {
                        item {
                            Surface(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        stringResource(R.string.dashboard_start_here),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                    Text(
                                        stringResource(R.string.dashboard_start_here_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(
                                            onClick = { onNavigateToAddExpense(false) },
                                            shape = RoundedCornerShape(12.dp)
                                        ) {
                                            Text(stringResource(R.string.dashboard_add_expense))
                                        }
                                        OutlinedButton(
                                            onClick = onNavigateToCreateGroup,
                                            shape = RoundedCornerShape(12.dp)
                                        ) {
                                            Text(stringResource(R.string.dashboard_create_group))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Date Range Selector
                    item {
                        val selectedDateRange by viewModel.selectedDashboardDateRange.collectAsState()
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(vertical = 2.dp)
                        ) {
                            items(listOf("This Month", "Last 30 Days", "This Year", "All")) { range ->
                                FilterChip(
                                    selected = selectedDateRange == range,
                                    onClick = { viewModel.updateDashboardDateRange(range) },
                                    label = { Text(dateRangeLabel(range), style = SplitUpType.Caption, fontWeight = if (selectedDateRange == range) FontWeight.Bold else FontWeight.Medium) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                                    ),
                                    shape = RoundedCornerShape(16.dp)
                                )
                            }
                        }
                    }



                    item {
                        val dashboardState by viewModel.dashboardUiState.collectAsState()
                        val dashboardData = (dashboardState as? com.finance.splitup.ui.state.DashboardUiState.Success)?.data ?: com.finance.splitup.ui.state.DashboardUiData()
                        // Hide the Financial Health page until a real entry exists.
                        val pagerPages = if (dashboardData.hasRealTransactions) listOf(0, 1, 2, 3) else listOf(0, 1, 3)
                        val pagerState = rememberPagerState(pageCount = { pagerPages.size })
                        LaunchedEffect(pagerPages.size) {
                            if (pagerState.currentPage > pagerPages.lastIndex) {
                                pagerState.scrollToPage(pagerPages.lastIndex)
                            }
                        }
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .tourTarget(TourHighlightArea.TOP_SUMMARY_CARD),
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                            elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                        ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        HorizontalPager(
                            state = pagerState,
                            modifier = Modifier.fillMaxWidth()
                        ) { page ->
                            when (pagerPages.getOrNull(page)) {
                                0 -> {
                                    Column(modifier = Modifier.fillMaxWidth()) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(stringResource(R.string.dashboard_card_spending_balances, dateRangeLabel(dashboardData.selectedDateRange)), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                                            IconButton(onClick = { isBalanceHidden = !isBalanceHidden }, modifier = Modifier.size(28.dp)) {
                                                Icon(
                                                    imageVector = if (isBalanceHidden) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                                    contentDescription = stringResource(R.string.dashboard_cd_toggle_privacy),
                                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                        Spacer(modifier = Modifier.height(10.dp))
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column(
                                                modifier = Modifier.clickable { onNavigateToPersonalExpenses(null) }
                                            ) {
                                                Text(stringResource(R.string.dashboard_total_spent), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f))
                                                Spacer(modifier = Modifier.height(2.dp))
                                                if (isBalanceHidden) {
                                                    Text("••••••", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                                                } else {
                                                    AnimatedAmountText(
                                                        targetAmount = dashboardData.totalSpent,
                                                        currencySymbol = currencySymbol,
                                                        fontSize = 22.sp,
                                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                                    )
                                                }
                                            }
                                            Column(
                                                modifier = Modifier.clickable { onNavigateToPersonalExpenses("INCOME") }
                                            ) {
                                                Text(stringResource(R.string.dashboard_net_cash_flow), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f))
                                                Spacer(modifier = Modifier.height(2.dp))
                                                if (isBalanceHidden) {
                                                    Text("••••••", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                                                } else {
                                                    AnimatedAmountText(
                                                        targetAmount = if (dashboardData.netCashFlow >= 0) dashboardData.netCashFlow else -dashboardData.netCashFlow,
                                                        currencySymbol = currencySymbol,
                                                        prefix = if (dashboardData.netCashFlow > 0.001) "+" else if (dashboardData.netCashFlow < -0.001) "-" else "",
                                                        fontSize = 22.sp,
                                                        color = if (dashboardData.netCashFlow > 0.001) EmeraldSuccess else if (dashboardData.netCashFlow < -0.001) CrimsonDanger else MaterialTheme.colorScheme.onPrimaryContainer
                                                    )
                                                }
                                            }
                                        }
                                        Spacer(modifier = Modifier.height(12.dp))
                                        HorizontalDivider(color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.25f))
                                        Spacer(modifier = Modifier.height(12.dp))
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { onNavigateToGroups() },
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column {
                                                Text(stringResource(R.string.dashboard_net_group_balances), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f))
                                                Spacer(modifier = Modifier.height(2.dp))
                                                if (isBalanceHidden) {
                                                    Text("••••••", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                                                } else {
                                                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                                        Text(text = stringResource(R.string.dashboard_owed_amount, currencySymbol, com.finance.splitup.data.LocaleFormats.fixed2(dashboardData.netGroupOwed)), style = SplitUpType.RowTitle, color = EmeraldSuccess)
                                                        Text(text = stringResource(R.string.dashboard_owe_amount, currencySymbol, com.finance.splitup.data.LocaleFormats.fixed2(dashboardData.netGroupOwes)), style = SplitUpType.RowTitle, color = CrimsonDanger)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                1 -> {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onNavigateToPersonalExpenses("INCOME") }
                                    ) {
                                        Text(stringResource(R.string.dashboard_card_income_flow, dateRangeLabel(dashboardData.selectedDateRange)), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                                        Spacer(modifier = Modifier.height(12.dp))
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column {
                                                Text(stringResource(R.string.dashboard_total_income), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f))
                                                Spacer(modifier = Modifier.height(2.dp))
                                                AnimatedAmountText(
                                                    targetAmount = dashboardData.totalIncome,
                                                    currencySymbol = currencySymbol,
                                                    fontSize = 22.sp,
                                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                                )
                                            }
                                            Column(horizontalAlignment = Alignment.End) {
                                                Text(stringResource(R.string.dashboard_net_cash_flow), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f))
                                                Spacer(modifier = Modifier.height(2.dp))
                                                AnimatedAmountText(
                                                    targetAmount = if (dashboardData.netCashFlow >= 0) dashboardData.netCashFlow else -dashboardData.netCashFlow,
                                                    currencySymbol = currencySymbol,
                                                    prefix = if (dashboardData.netCashFlow > 0.001) "+" else if (dashboardData.netCashFlow < -0.001) "-" else "",
                                                    fontSize = 22.sp,
                                                    color = if (dashboardData.netCashFlow > 0.001) EmeraldSuccess else if (dashboardData.netCashFlow < -0.001) CrimsonDanger else MaterialTheme.colorScheme.onPrimaryContainer
                                                )
                                            }
                                        }
                                        Spacer(modifier = Modifier.height(10.dp))
                                    }
                                }
                                2 -> {
                                    val totalLimit = budgets.values.sum()
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onNavigateToGroups() }
                                    ) {
                                        Text(stringResource(R.string.dashboard_card_financial_health), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                                        Spacer(modifier = Modifier.height(12.dp))
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column {
                                                Text(stringResource(R.string.dashboard_period_budget_spent), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f))
                                                Spacer(modifier = Modifier.height(2.dp))
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    AnimatedAmountText(
                                                        targetAmount = dashboardData.totalSpent,
                                                        currencySymbol = currencySymbol,
                                                        fontSize = 20.sp,
                                                        fontWeight = FontWeight.ExtraBold,
                                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                                    )
                                                    Text(" / $currencySymbol${com.finance.splitup.data.LocaleFormats.fixed2(totalLimit)}", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                                                }
                                            }
                                            Column(horizontalAlignment = Alignment.End) {
                                                Text(stringResource(R.string.dashboard_active_groups_label), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f))
                                                Spacer(modifier = Modifier.height(2.dp))
                                                Text("${groups.size} Groups", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                                            }
                                        }
                                        Spacer(modifier = Modifier.height(10.dp))
                                    }
                                }
                                3 -> {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onNavigateToPersonalExpenses("INVESTMENT") }
                                    ) {
                                        Text(stringResource(R.string.dashboard_card_investments, dateRangeLabel(dashboardData.selectedDateRange)), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                                        Spacer(modifier = Modifier.height(12.dp))
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column {
                                                Text(stringResource(R.string.dashboard_total_investments), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f))
                                                Spacer(modifier = Modifier.height(2.dp))
                                                AnimatedAmountText(
                                                    targetAmount = dashboardData.totalInvestments,
                                                    currencySymbol = currencySymbol,
                                                    fontSize = 22.sp,
                                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                                )
                                            }
                                            Column(horizontalAlignment = Alignment.End) {
                                                Text(stringResource(R.string.dashboard_asset_allocation), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f))
                                                Spacer(modifier = Modifier.height(2.dp))
                                                Text(text = "📈 Portfolio Growth", style = SplitUpType.RowTitle, color = MaterialTheme.colorScheme.onPrimaryContainer)
                                            }
                                        }
                                        Spacer(modifier = Modifier.height(10.dp))
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            repeat(pagerPages.size) { index ->
                                val isSelected = pagerState.currentPage == index
                                val dotWidth by animateDpAsState(
                                    targetValue = if (isSelected) 18.dp else 6.dp,
                                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                                    label = "dotWidth"
                                )
                                val dotColor by animateColorAsState(
                                    targetValue = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.35f),
                                    label = "dotColor"
                                )
                                // Swipe can be unreliable inside the nested scroll
                                // hierarchy on some devices, so the dots are tappable too
                                // (24dp hit area around the 6dp visual).
                                Box(
                                    modifier = Modifier
                                        .padding(horizontal = 3.dp)
                                        .size(width = 24.dp, height = 24.dp)
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null
                                        ) { coroutineScope.launch { pagerState.animateScrollToPage(index) } },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .height(6.dp)
                                            .width(dotWidth)
                                            .clip(CircleShape)
                                            .background(dotColor)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                // Budgets are monthly: compare this month's spend, not all-time.
                val exceededBudgetsCount = remember(expenses, budgets, viewModel.defaultCurrency) {
                    budgets.count { (cat, limit) ->
                        val spent = sumConvertedExpenses(
                            expenses.filter {
                                it.category == cat && com.finance.splitup.data.DateUtils.matchesDateRange(it.date, it.updatedAt, "This Month")
                            },
                            viewModel.defaultCurrency
                        )
                        limit > 0.0 && spent >= limit
                    }
                }
                val recurringCount = remember(recurringExpenses) {
                    recurringExpenses.count { !it.isIncome && it.category != com.finance.splitup.data.ExpenseCategories.INCOME }
                }

                // Follow the selected date range, like the hero card above.
                // viewModel.netCashFlow is all-time and contradicted the card.
                val chipDashboardState by viewModel.dashboardUiState.collectAsState()
                val rangeCashFlow = (chipDashboardState as? com.finance.splitup.ui.state.DashboardUiState.Success)?.data?.netCashFlow ?: 0.0

                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(horizontal = 2.dp)
                ) {
                    if (pendingPayments.isNotEmpty()) {
                        item {
                            SuggestionChip(
                                onClick = onNavigateToPaymentReview,
                                label = { Text("🔔 ${pendingPayments.size} detected payment${if (pendingPayments.size == 1) "" else "s"} to review", style = SplitUpType.ChipLabelMedium) },
                                colors = SuggestionChipDefaults.suggestionChipColors(
                                    containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                                    labelColor = MaterialTheme.colorScheme.primary
                                ),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f))
                            )
                        }
                    }
                    if (exceededBudgetsCount > 0) {
                        item {
                            SuggestionChip(
                                onClick = onNavigateToBudgets,
                                label = { Text("⚠️ $exceededBudgetsCount budget exceeded", style = SplitUpType.ChipLabelMedium) },
                                colors = SuggestionChipDefaults.suggestionChipColors(containerColor = MaterialTheme.colorScheme.surfaceVariant, labelColor = CrimsonDanger),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            )
                        }
                    }
                    if (rangeCashFlow > 0.001) {
                        item {
                            SuggestionChip(
                                onClick = onNavigateToInsights,
                                label = { Text("💡 Positive cash flow", style = SplitUpType.ChipLabelMedium) },
                                colors = SuggestionChipDefaults.suggestionChipColors(
                                    containerColor = EmeraldSuccess.copy(alpha = 0.15f),
                                    labelColor = EmeraldSuccess
                                ),
                                border = BorderStroke(1.dp, EmeraldSuccess.copy(alpha = 0.3f))
                            )
                        }
                    } else if (rangeCashFlow < -0.001) {
                        item {
                            SuggestionChip(
                                onClick = onNavigateToInsights,
                                label = { Text("⚠️ Negative cash flow", style = SplitUpType.ChipLabelMedium) },
                                colors = SuggestionChipDefaults.suggestionChipColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                    labelColor = CrimsonDanger
                                ),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            )
                        }
                    }
                    if (recurringCount > 0) {
                        item {
                            SuggestionChip(
                                onClick = onNavigateToSubscriptions,
                                label = { Text("🔔 $recurringCount subscriptions active", style = SplitUpType.ChipLabelMedium) },
                                colors = SuggestionChipDefaults.suggestionChipColors(containerColor = MaterialTheme.colorScheme.primaryContainer, labelColor = MaterialTheme.colorScheme.primary),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f))
                            )
                        }
                    }
                }
            }

            // Mirror the hero card: the analytics donut follows the selected
            // date-range chips instead of summing all-time spend against
            // monthly budget limits. Hidden when the range has no data (#12).
            if (hasRealTransactions && rangeFilteredExpenses.any { it.category != ExpenseCategories.INCOME && it.amount != 0.0 }) {
                item {
                    BudgetAndCategoryAnalyticsCard(
                        expenses = rangeFilteredExpenses,
                        budgets = budgets,
                        defaultCurrency = viewModel.defaultCurrency,
                        onCategoryClick = { category ->
                            selectedDashboardCategory = if (selectedDashboardCategory == category) "All" else category
                        }
                    )
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.dashboard_recent_expenses),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = { onNavigateToPersonalExpenses(null) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(stringResource(R.string.dashboard_view_all), maxLines = 1, softWrap = false)
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)
                ) {
                    val cats = listOf("All", ExpenseCategories.FOOD, ExpenseCategories.TRANSPORT, ExpenseCategories.SHOPPING, ExpenseCategories.BILLS, ExpenseCategories.ENTERTAINMENT)
                    items(cats, key = { it }) { cat ->
                        FilterChip(
                            modifier = Modifier.animateItem(),
                            selected = selectedDashboardCategory == cat,
                            onClick = { selectedDashboardCategory = cat },
                            label = {
                                Text(
                                    if (cat == "All") stringResource(R.string.dashboard_all) else cat
                                )
                            }
                        )
                    }
                }
            }

            if (groupedExpenseEntries.isEmpty() || groupedExpenseEntries.all { it.second.isEmpty() }) {
                item {
                    val emptyTitle = if (selectedDashboardCategory == "All") {
                        stringResource(R.string.dashboard_empty_title_all)
                    } else {
                        stringResource(R.string.dashboard_empty_title_category, selectedDashboardCategory)
                    }
                    val emptyDesc = if (selectedDashboardCategory == "All") {
                        stringResource(R.string.dashboard_empty_desc_all)
                    } else {
                        stringResource(R.string.dashboard_empty_desc_category, selectedDashboardCategory)
                    }
                    com.finance.splitup.ui.components.EmptyStateComponent(
                        icon = Icons.AutoMirrored.Rounded.ReceiptLong,
                        title = emptyTitle,
                        description = emptyDesc,
                        primaryActionText = stringResource(R.string.dashboard_btn_add_expense),
                        onPrimaryAction = { onNavigateToAddExpense(false) },
                        secondaryActionText = stringResource(R.string.dashboard_btn_scan_receipt),
                        onSecondaryAction = onNavigateToScanner
                    )
                }
            } else {
                groupedExpenseEntries.forEach { (date, dateExpenses) ->
                    stickyHeader(key = date) {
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
                                    text = "${dateExpenses.size} items",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    items(dateExpenses, key = { it.id }) { expense ->
                        ExpenseItemCard(
                            modifier = Modifier.animateItem(),
                            expense = expense,
                            viewModel = viewModel,
                            onDelete = { viewModel.deleteExpense(expense.id) },
                            onEdit = { onNavigateToEditExpense(expense.id) }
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
                        text = stringResource(R.string.dashboard_active_groups_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = onNavigateToGroups,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(stringResource(R.string.dashboard_view_all), maxLines = 1, softWrap = false)
                    }
                }
            }

            if (sortedGroups.isEmpty()) {
                item {
                    Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        Text(stringResource(R.string.dashboard_no_groups), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            } else {
                items(sortedGroups.take(3), key = { it.id }) { group ->
                    GroupCard(
                        modifier = Modifier.animateItem(),
                        group = group,
                        viewModel = viewModel,
                        onClick = { onNavigateToGroupDetail(group.id, 0) }
                    )
                }
            }
        }
            }
      }

      // Full-screen dimming scrim when FAB menu is expanded
      AnimatedVisibility(
          visible = isFabExpanded,
          enter = fadeIn(animationSpec = tween(200)),
          exit = fadeOut(animationSpec = tween(200)),
          modifier = Modifier.fillMaxSize()
      ) {
          Box(
              modifier = Modifier
                  .fillMaxSize()
                  .background(Color.Black.copy(alpha = 0.5f))
                  .clickable(
                      indication = null,
                      interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                  ) {
                      isFabExpanded = false
                  }
          )
      }

      // Speed Dial Fab Menu rendered on top of dimming scrim at bottom end
      Box(
          modifier = Modifier
              .fillMaxSize()
              .navigationBarsPadding()
              .padding(16.dp),
          contentAlignment = Alignment.BottomEnd
      ) {
          SpeedDialFabMenu(
              isExpanded = isFabExpanded,
              onToggle = { isFabExpanded = !isFabExpanded },
              onNavigateToAddExpense = onNavigateToAddExpense,
              onNavigateToGroupExpense = {
                  if (groups.isEmpty()) {
                      onNavigateToCreateGroup()
                  } else {
                      showGroupPickerForExpense = true
                  }
              },
              onNavigateToScanner = onNavigateToScanner,
              onNavigateToCreateGroup = onNavigateToCreateGroup
          )
      }
    }
}

    if (showGroupPickerForExpense) {
        AlertDialog(
            onDismissRequest = { showGroupPickerForExpense = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(stringResource(R.string.dashboard_select_group), fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.heightIn(max = 240.dp)) {
                        items(groups, key = { it.id }) { group ->
                            Surface(
                                modifier = Modifier
                                    .animateItem()
                                    .fillMaxWidth()
                                    .clickable {
                                        showGroupPickerForExpense = false
                                        onNavigateToAddGroupExpense(group.id)
                                    },
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(group.name, fontWeight = FontWeight.SemiBold)
                                    Icon(Icons.Rounded.ChevronRight, contentDescription = stringResource(R.string.dashboard_cd_view_group))
                                }
                            }
                        }
                    }
                    HorizontalDivider()
                    TextButton(
                        onClick = {
                            showGroupPickerForExpense = false
                            onNavigateToCreateGroup()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.GroupAdd, contentDescription = stringResource(R.string.dashboard_cd_create_group))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("+ Add a New Group", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showGroupPickerForExpense = false }) {
                    Text(stringResource(R.string.dashboard_cancel))
                }
            }
        )
    }

    if (showNotificationsSheet) {
        NotificationTraySheet(
            viewModel = viewModel,
            activeNotifications = activeNotificationItems,
            onNavigateToGroupDetail = { gId, tab ->
                showNotificationsSheet = false
                onNavigateToGroupDetail(gId, tab)
            },
            onDismiss = { showNotificationsSheet = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationTraySheet(
    viewModel: FinanceViewModel,
    activeNotifications: List<Pair<String, String>>,
    onNavigateToGroupDetail: (String, Int) -> Unit = { _, _ -> },
    onDismiss: () -> Unit
) {
    val dismissedNotifications by viewModel.dismissedNotifications.collectAsState()
    val pendingApprovalRequests by viewModel.pendingApprovalRequests.collectAsState()
    val groups by viewModel.groups.collectAsState()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.NotificationsActive, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text(stringResource(R.string.dashboard_notifications_title), style = SplitUpType.ScreenSubtitleStrong)
                }
                if (activeNotifications.isNotEmpty() || pendingApprovalRequests.isNotEmpty()) {
                    TextButton(
                        onClick = {
                            if (activeNotifications.isNotEmpty()) {
                                viewModel.dismissNotifications(activeNotifications.map { it.first })
                            }
                            pendingApprovalRequests.forEach { req ->
                                viewModel.rejectGroupRequest(req)
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(stringResource(R.string.dashboard_clear_all), color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false)
                    }
                }
            }

            HorizontalDivider()

            if (activeNotifications.isEmpty() && pendingApprovalRequests.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = stringResource(R.string.dashboard_cd_all_caught_up), tint = EmeraldSuccess, modifier = Modifier.size(56.dp))
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(stringResource(R.string.dashboard_all_caught_up), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (dismissedNotifications.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(16.dp))
                        OutlinedButton(
                            onClick = { viewModel.clearDismissedNotifications() },
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = stringResource(R.string.dashboard_cd_reset_cleared), modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.dashboard_reset_cleared), style = SplitUpType.BodySmallAlt)
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (pendingApprovalRequests.isNotEmpty()) {
                        item {
                            Text(stringResource(R.string.dashboard_pending_approvals), style = SplitUpType.CardTitle, color = MaterialTheme.colorScheme.primary)
                        }
                        items(pendingApprovalRequests, key = { "req_${it.id}" }) { req ->
                            Card(
                                modifier = Modifier
                                    .animateItem()
                                    .fillMaxWidth()
                                    .clickable { onNavigateToGroupDetail(req.groupId, 1) },
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)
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
                                        Text(stringResource(R.string.dashboard_approval_needed, req.groupName), style = SplitUpType.ItemTitle, color = MaterialTheme.colorScheme.onTertiaryContainer)
                                        Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.primary) {
                                            Text(req.requestType.replace("_", " "), modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp), style = SplitUpType.MicroLabel, color = MaterialTheme.colorScheme.onPrimary)
                                        }
                                    }
                                    Text("${req.requestedBy} requested ${req.requestType.lowercase().replace("_", " ")} in '${req.groupName}'.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onTertiaryContainer)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Button(
                                            onClick = { viewModel.approveGroupRequest(req) },
                                            modifier = Modifier.weight(1f),
                                            shape = RoundedCornerShape(10.dp),
                                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldSuccess, contentColor = androidx.compose.ui.graphics.Color.White)
                                        ) {
                                            Icon(Icons.Rounded.Check, contentDescription = stringResource(R.string.dashboard_cd_approve), modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(stringResource(R.string.dashboard_approve), fontWeight = FontWeight.Bold)
                                        }
                                        OutlinedButton(
                                            onClick = { viewModel.rejectGroupRequest(req) },
                                            modifier = Modifier.weight(1f),
                                            shape = RoundedCornerShape(10.dp),
                                            colors = ButtonDefaults.outlinedButtonColors(contentColor = CrimsonDanger)
                                        ) {
                                            Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.dashboard_cd_decline), modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(stringResource(R.string.dashboard_decline), fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (activeNotifications.isNotEmpty()) {
                        if (pendingApprovalRequests.isNotEmpty()) {
                            item {
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(stringResource(R.string.dashboard_active_alerts), style = SplitUpType.CardTitle, color = MaterialTheme.colorScheme.onBackground)
                            }
                        }
                        items(activeNotifications, key = { it.first }) { (key, note) ->
                            val matchingGroup = groups.find { note.contains("'${it.name}'", ignoreCase = true) }
                            Surface(
                                modifier = Modifier
                                    .animateItem()
                                    .fillMaxWidth()
                                    .let { mod ->
                                        if (matchingGroup != null) {
                                            mod.clickable { onNavigateToGroupDetail(matchingGroup.id, 1) }
                                        } else {
                                            mod
                                        }
                                    },
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                            ) {
                                Row(
                                    modifier = Modifier.padding(16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(Icons.Rounded.Info, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                    Text(note, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                                    IconButton(onClick = { viewModel.dismissNotifications(listOf(key)) }, modifier = Modifier.size(32.dp)) {
                                        Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.dashboard_cd_dismiss), tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
fun SpeedDialFabMenu(
    isExpanded: Boolean,
    onToggle: () -> Unit,
    onNavigateToAddExpense: (Boolean) -> Unit,
    onNavigateToGroupExpense: () -> Unit,
    onNavigateToScanner: () -> Unit,
    onNavigateToCreateGroup: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val rotation by animateFloatAsState(
        targetValue = if (isExpanded) 45f else 0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow),
        label = "fabRotation"
    )
    val fabInteraction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val fabPressed by fabInteraction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (fabPressed) 0.9f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
        label = "fabPressScale"
    )

    Box(contentAlignment = Alignment.BottomEnd) {
        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(bottom = 8.dp)
        ) {
            AnimatedVisibility(
                visible = isExpanded,
                enter = fadeIn() + expandVertically(expandFrom = Alignment.Bottom),
                exit = fadeOut() + shrinkVertically(shrinkTowards = Alignment.Bottom)
            ) {
                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(bottom = 4.dp)
                ) {
                    SpeedDialActionItem(
                        icon = Icons.Rounded.AccountBalance,
                        label = stringResource(R.string.dashboard_quick_log_income),
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onToggle()
                            onNavigateToAddExpense(true)
                        }
                    )
                    SpeedDialActionItem(
                        icon = Icons.Rounded.GroupAdd,
                        label = stringResource(R.string.dashboard_quick_create_group),
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onToggle()
                            onNavigateToCreateGroup()
                        }
                    )
                    SpeedDialActionItem(
                        icon = Icons.AutoMirrored.Rounded.ReceiptLong,
                        label = stringResource(R.string.dashboard_quick_scan_receipt),
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onToggle()
                            onNavigateToScanner()
                        }
                    )
                    SpeedDialActionItem(
                        icon = Icons.Rounded.Groups,
                        label = stringResource(R.string.dashboard_quick_group_expense),
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onToggle()
                            onNavigateToGroupExpense()
                        }
                    )
                    SpeedDialActionItem(
                        icon = Icons.Rounded.Person,
                        label = stringResource(R.string.dashboard_quick_personal_expense),
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onToggle()
                            onNavigateToAddExpense(false)
                        }
                    )
                }
            }

            // Read outside semantics: that lambda is not composable.
            val quickActionsDescription = stringResource(R.string.dashboard_cd_quick_actions)
            FloatingActionButton(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onToggle()
                },
                interactionSource = fabInteraction,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .semantics { contentDescription = quickActionsDescription }
                    .tourTarget(TourHighlightArea.BOTTOM_RIGHT_FAB)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = stringResource(R.string.dashboard_cd_add_expense),
                    modifier = Modifier.graphicsLayer {
                        rotationZ = rotation
                        scaleX = pressScale
                        scaleY = pressScale
                    }
                )
            }
        }
    }
}

@Composable
fun SpeedDialActionItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            shadowElevation = 4.dp,
            tonalElevation = 2.dp
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
            )
        }
        SmallFloatingActionButton(
            onClick = onClick,
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            shape = CircleShape
        ) {
            Icon(imageVector = icon, contentDescription = label, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
fun ExpenseItemCard(expense: Expense, viewModel: FinanceViewModel, onDelete: () -> Unit, onEdit: () -> Unit, modifier: Modifier = Modifier) {
    var showDeleteConfirmDialog by remember { mutableStateOf(false) }
    var isExpanded by remember { mutableStateOf(false) }

    val categoryIcon = getCategoryIcon(expense.category)

    SwipeableItemContainer(
        onDelete = { showDeleteConfirmDialog = true },
        onEdit = onEdit,
        modifier = modifier
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = expense.lineItems.isNotEmpty()) {
                        isExpanded = !isExpanded
                    }
                    .animateContentSize(animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val catColor = getCategoryColor(expense.category)
                    Surface(
                        shape = CircleShape,
                        color = catColor.copy(alpha = 0.22f),
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = categoryIcon,
                                contentDescription = null,
                                tint = catColor,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = selfAwarePaymentTitle(expense.title, viewModel.currentUserName), style = SplitUpType.ItemTitleMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        if (expense.description.isNotBlank()) {
                            Text(text = expense.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        val formattedDate = com.finance.splitup.data.DateUtils.formatDisplayDate(expense.date, expense.updatedAt)
                        Text(
                            text = "$formattedDate • ${expense.paidBy} • ${expense.paymentMethod}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 2,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                        )
                        // A converted row names the day of the rate it used.
                        if (expense.fxRateDate > 0L) {
                            Text(
                                text = stringResource(R.string.dashboard_rate_from, com.finance.splitup.data.FxRate.displayLabel(expense.fxRateDate)),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                        }
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        val expCurrencySymbol = Currencies.getSymbol(expense.currency)
                        val isIncome = expense.category == ExpenseCategories.INCOME
                        val amountColor = if (isIncome) EmeraldSuccess else CrimsonDanger
                        // The device language decides the grouping and decimal mark.
                        val shownAmount = com.finance.splitup.data.LocaleFormats.amount(expense.amount)
                        Text(text = if (isIncome) "+$expCurrencySymbol$shownAmount" else "-$expCurrencySymbol$shownAmount", style = SplitUpType.ItemTitle, color = amountColor)
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = onEdit, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Rounded.Edit, contentDescription = stringResource(R.string.dashboard_cd_edit), tint = MaterialTheme.colorScheme.outline, modifier = Modifier.size(16.dp))
                            }
                            IconButton(onClick = { showDeleteConfirmDialog = true }, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = stringResource(R.string.dashboard_cd_delete), tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }

                if (expense.lineItems.isNotEmpty()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = if (isExpanded) stringResource(R.string.dashboard_hide_receipt_items)
                                  else stringResource(R.string.dashboard_view_receipt_items, expense.lineItems.size),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    AnimatedVisibility(
                        visible = isExpanded,
                        enter = expandVertically(animationSpec = tween(250)) + fadeIn(animationSpec = tween(250)),
                        exit = shrinkVertically(animationSpec = tween(200)) + fadeOut(animationSpec = tween(150))
                    ) {
                        ReceiptLineItemsBreakdownView(
                            lineItems = expense.lineItems,
                            currencySymbol = Currencies.getSymbol(expense.currency)
                        )
                    }
                }
            }
        }
    }

    if (showDeleteConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirmDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(stringResource(R.string.dashboard_delete_title), fontWeight = FontWeight.SemiBold) },
            text = { Text(stringResource(R.string.dashboard_delete_message, expense.title)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirmDialog = false
                        onDelete()
                    }
                ) {
                    Text(stringResource(R.string.dashboard_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirmDialog = false }) {
                    Text(stringResource(R.string.dashboard_cancel))
                }
            }
        )
    }
}



