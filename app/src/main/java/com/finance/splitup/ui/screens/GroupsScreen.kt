package com.finance.splitup.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.layout.AnimatedPane
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffold
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffoldRole
import androidx.compose.material3.adaptive.navigation.rememberListDetailPaneScaffoldNavigator
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.finance.splitup.ui.components.tourTarget
import com.finance.splitup.ui.components.TourHighlightArea
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.animation.core.*
import com.finance.splitup.R
import com.finance.splitup.data.Currencies
import com.finance.splitup.data.ExpenseCategories
import com.finance.splitup.data.Group
import com.finance.splitup.ui.theme.*
import com.finance.splitup.viewmodel.FinanceViewModel
import kotlinx.coroutines.launch
import com.finance.splitup.data.UiMessage
import com.finance.splitup.ui.theme.SplitUpType

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3AdaptiveApi::class)
@Composable
fun GroupsScreen(
    viewModel: FinanceViewModel,
    onNavigateToGroupDetail: (String) -> Unit,
    onNavigateToCreateGroup: () -> Unit,
    onNavigateToAddExpense: (String) -> Unit,
    onNavigateToGlobalSearch: () -> Unit = {},
    onNavigateToFindFriends: () -> Unit = {},
    onNavigateToSettings: () -> Unit = {}
) {
    val context = LocalContext.current
    val groups by viewModel.groups.collectAsState()
    var selectedGroupId by remember { mutableStateOf<String?>(groups.firstOrNull()?.id) }
    var selectedGroupTypeFilter by remember { mutableStateOf<String?>(null) }
    var isRefreshing by remember { mutableStateOf(false) }

    val filteredGroups = remember(groups, selectedGroupTypeFilter) {
        groups.filter { group ->
            if (selectedGroupTypeFilter == "Archived") {
                group.isArchived
            } else {
                !group.isArchived && (selectedGroupTypeFilter == null || group.type.equals(selectedGroupTypeFilter, ignoreCase = true))
            }
        }
    }

    val navigator = rememberListDetailPaneScaffoldNavigator<String>()
    val coroutineScope = rememberCoroutineScope()
    var showJoinDialog by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }



    Box(modifier = Modifier.fillMaxSize()) {
        ListDetailPaneScaffold(
        directive = navigator.scaffoldDirective,
        value = navigator.scaffoldValue,
        listPane = {
            AnimatedPane {
                Scaffold(
                    topBar = {
                        TopAppBar(
                            title = { Text(stringResource(R.string.groups_title), style = SplitUpType.ScreenSubtitle) },
                            actions = {
                                IconButton(onClick = onNavigateToGlobalSearch) {
                                    Icon(Icons.Rounded.Search, contentDescription = stringResource(R.string.groups_search_cd), tint = MaterialTheme.colorScheme.onSurface)
                                }
                                Box {
                                    IconButton(onClick = { showMenu = true }) {
                                        Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.groups_more_cd), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    DropdownMenu(
                                        expanded = showMenu,
                                        onDismissRequest = { showMenu = false }
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.groups_find_friends)) },
                                            onClick = {
                                                showMenu = false
                                                onNavigateToFindFriends()
                                            },
                                            leadingIcon = { Icon(Icons.Rounded.People, contentDescription = null, tint = MaterialTheme.colorScheme.primary) }
                                        )
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.groups_join_by_id)) },
                                            onClick = {
                                                showMenu = false
                                                showJoinDialog = true
                                            },
                                            leadingIcon = { Icon(Icons.Rounded.Link, contentDescription = null, tint = MaterialTheme.colorScheme.primary) }
                                        )
                                    }
                                }
                            },
                            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
                        )
                    },
                    floatingActionButton = {
                        FloatingActionButton(
                            onClick = onNavigateToCreateGroup,
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.groups_new_group_cd))
                        }
                    }
                ) { innerPadding ->
                    if (showJoinDialog) {
                        JoinGroupDialog(
                            onDismiss = { showJoinDialog = false },
                            onJoin = { rawInput ->
                                // Accept a full invite URL or QR payload, not just
                                // the bare id — users paste what they copied.
                                val groupId = (try {
                                    val uri = android.net.Uri.parse(rawInput.trim())
                                    if (uri.scheme == "http" || uri.scheme == "https" || uri.scheme == "splitup") {
                                        uri.getQueryParameter("groupId")
                                            ?: uri.getQueryParameter("id")
                                            ?: if (uri.path?.startsWith("/invite") == true || uri.path?.startsWith("/group") == true || uri.path?.startsWith("/join") == true) uri.lastPathSegment else null
                                    } else null
                                } catch (_: Exception) {
                                    null
                                }) ?: rawInput.trim()
                                showJoinDialog = false
                                viewModel.joinGroupViaInvite(
                                    groupId = groupId,
                                    onJoined = {
                                        onNavigateToGroupDetail(groupId)
                                    },
                                    onError = { err ->
                                        UiMessage.show(err)
                                    }
                                )
                            }
                        )
                    }
                    val selfName = viewModel.currentUserName
                    val selfEmail = viewModel.currentUserEmail
                    val pendingInvitationGroups = remember(groups, selfName, selfEmail) {
                        groups.filter { g ->
                            // The owner is never invited to their own group, even
                            // when another account has the same display name. A
                            // member is not invited either: a stale pending row
                            // pushed back by an older client kept the invite card
                            // beside the joined group.
                            !viewModel.isGroupOwner(g) &&
                                !com.finance.splitup.data.GroupIdentity.isJoinedMember(g, selfName, selfEmail) &&
                                g.invitedMembers.any { viewModel.isUserMatch(it, selfName, selfEmail) }
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        // The filter row is a fixed header, not a list item: in the
                        // short two-pane landscape list it fell on the bottom edge of
                        // the pane and was cut off. As a header it keeps its own
                        // height, so every chip is fully visible in portrait and in
                        // landscape.
                        GroupTypeFilterRow(
                            selectedType = selectedGroupTypeFilter,
                            onSelectType = { selectedGroupTypeFilter = it },
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp)
                        )
                        PullToRefreshBox(
                            isRefreshing = isRefreshing,
                            onRefresh = {
                                isRefreshing = true
                                viewModel.refreshData()
                                isRefreshing = false
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                        ) {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 10.dp, vertical = 2.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                // The floating add button sits over the list. The last row
                                // must be able to scroll clear of it at a large text
                                // setting, so the list carries the button's height and
                                // margin as bottom padding.
                                contentPadding = PaddingValues(bottom = 96.dp)
                            ) {
                                item {
                                    val currencySymbol = com.finance.splitup.data.Currencies.getSymbol(viewModel.defaultCurrency)
                                    val totalNetOwed = groups.filter { !it.isArchived }.sumOf { group ->
                                        viewModel.getUserNetBalance(group, viewModel.defaultCurrency)
                                    }
                                    Card(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .tourTarget(TourHighlightArea.CENTER_GROUPS_LIST),
                                        shape = RoundedCornerShape(20.dp),
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                                        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Surface(
                                                shape = CircleShape,
                                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                                                modifier = Modifier.size(52.dp)
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.PieChart,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(28.dp),
                                                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                                                    )
                                                }
                                            }
                                            Spacer(modifier = Modifier.width(16.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(stringResource(R.string.groups_total_net_balance), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f))
                                                // The blue card keeps its own foreground colour: red on blue
                                                // is unreadable, and a zero balance must not read "+€0.00".
                                                AnimatedAmountText(
                                                    targetAmount = kotlin.math.abs(totalNetOwed),
                                                    currencySymbol = currencySymbol,
                                                    prefix = when {
                                                        totalNetOwed > 0.01 -> "+"
                                                        totalNetOwed < -0.01 -> "-"
                                                        else -> ""
                                                    },
                                                    fontSize = 24.sp,
                                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                                )
                                                Text(stringResource(R.string.groups_across_active), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f))
                                            }
                                        }
                                    }
                                }

                                if (pendingInvitationGroups.isNotEmpty()) {
                                    item {
                                        Text(stringResource(R.string.groups_pending_invitations), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = MaterialTheme.colorScheme.primary)
                                    }
                                    items(pendingInvitationGroups, key = { "pending_${it.id}" }) { group ->
                                        Card(
                                            modifier = Modifier
                                                .animateItem()
                                                .fillMaxWidth(),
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
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(group.name, style = SplitUpType.RowTitle, color = MaterialTheme.colorScheme.onTertiaryContainer)
                                                        Text(stringResource(R.string.groups_invited_by, group.createdBy), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.8f))
                                                    }
                                                    val activeCount = group.members.size
                                                    Text(
                                                        if (activeCount == 1) stringResource(R.string.groups_active_member_one)
                                                        else stringResource(R.string.groups_active_members, activeCount),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onTertiaryContainer
                                                    )
                                                }
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    Button(
                                                        onClick = { viewModel.acceptGroupInvitation(group.id) },
                                                        modifier = Modifier.weight(1f),
                                                        shape = RoundedCornerShape(10.dp)
                                                    ) {
                                                        Text(stringResource(R.string.groups_accept), fontWeight = FontWeight.Bold)
                                                    }
                                                    OutlinedButton(
                                                        onClick = { viewModel.declineGroupInvitation(group.id) },
                                                        modifier = Modifier.weight(1f),
                                                        shape = RoundedCornerShape(10.dp)
                                                    ) {
                                                        Text(stringResource(R.string.groups_decline), fontWeight = FontWeight.Bold)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                item {
                                    Text(
                                        if (selectedGroupTypeFilter == "Archived") stringResource(R.string.groups_archived_groups)
                                        else stringResource(R.string.groups_your_active_groups),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 18.sp
                                    )
                                }

                                if (filteredGroups.isEmpty()) {
                                    if (isRefreshing) {
                                        items(3) {
                                            ShimmerGroupCard()
                                        }
                                    } else {
                                        item {
                                            com.finance.splitup.ui.components.EmptyStateComponent(
                                                icon = Icons.Rounded.Groups,
                                                title = stringResource(R.string.groups_empty_title),
                                                description = stringResource(R.string.groups_empty_desc),
                                                primaryActionText = stringResource(R.string.groups_create_group),
                                                onPrimaryAction = onNavigateToCreateGroup
                                            )
                                        }
                                    }
                                } else {
                                    items(filteredGroups) { group ->
                                        GroupCard(
                                            modifier = Modifier.animateItem(),
                                            group = group,
                                            viewModel = viewModel,
                                            onClick = {
                                                selectedGroupId = group.id
                                                if (navigator.scaffoldDirective.maxHorizontalPartitions > 1) {
                                                    coroutineScope.launch {
                                                        navigator.navigateTo(ListDetailPaneScaffoldRole.Detail, group.id)
                                                    }
                                                } else {
                                                    onNavigateToGroupDetail(group.id)
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        detailPane = {
            AnimatedPane(modifier = Modifier.padding(start = 12.dp)) {
                val selectedGroup = groups.find { it.id == selectedGroupId } ?: groups.firstOrNull()
                if (selectedGroup != null) {
                    GroupDetailContent(
                        group = selectedGroup,
                        viewModel = viewModel,
                        // The + in the detail pane opens the add-expense form, the
                        // same as the + on the full group screen. It used to open
                        // the group itself, which looked like a tap that did nothing.
                        onAddExpense = { onNavigateToAddExpense(selectedGroup.id) },
                        onBack = if (navigator.scaffoldDirective.maxHorizontalPartitions == 1) {
                            {
                                coroutineScope.launch {
                                    navigator.navigateBack()
                                }
                            }
                        } else null
                    )
                } else {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(stringResource(R.string.groups_select_group), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    )
}
}

/** The stored type stays English; only the chip shows the device language. */
@Composable
private fun groupTypeLabel(type: String): String = when (type) {
    "Trip" -> stringResource(R.string.groups_type_trip)
    "Roommates" -> stringResource(R.string.groups_type_roommates)
    "Dinner" -> stringResource(R.string.groups_type_dinner)
    "Other" -> stringResource(R.string.groups_type_other)
    "Archived" -> stringResource(R.string.groups_type_archived)
    else -> type
}

/**
 * The group type filter chips. The row scrolls sideways; the fade marks that
 * more filters are off-screen, and the end padding keeps the last chip clear of
 * the fade when the row is scrolled to the end. It sits above the list, never
 * inside it, so the row keeps its own height in portrait and in the short
 * landscape list.
 */
@Composable
private fun GroupTypeFilterRow(
    selectedType: String?,
    onSelectType: (String?) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.fillMaxWidth()) {
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(start = 2.dp, end = 30.dp)
        ) {
            item {
                FilterChip(
                    selected = selectedType == null,
                    onClick = { onSelectType(null) },
                    label = { Text(stringResource(R.string.groups_all)) },
                    shape = RoundedCornerShape(10.dp)
                )
            }
            val types = listOf("Trip", "Roommates", "Dinner", "Other", "Archived")
            items(types) { type ->
                FilterChip(
                    selected = selectedType == type,
                    onClick = { onSelectType(if (selectedType == type) null else type) },
                    label = {
                        Text(
                            text = groupTypeLabel(type),
                            maxLines = 1,
                            softWrap = false,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                        )
                    },
                    shape = RoundedCornerShape(10.dp)
                )
            }
        }
        // The end fade must not take part in the row's height. "fillMaxHeight"
        // inside the header made the chip row as tall as the whole pane, so the
        // list under it had no height left and drew nothing. "matchParentSize"
        // follows the row instead of growing it.
        Box(
            modifier = Modifier.matchParentSize(),
            contentAlignment = Alignment.CenterEnd
        ) {
            Box(
                modifier = Modifier
                    .width(28.dp)
                    .fillMaxHeight()
                    .background(
                        Brush.horizontalGradient(
                            0f to Color.Transparent,
                            1f to MaterialTheme.colorScheme.background
                        )
                    )
            )
        }
    }
}

@Composable
fun GroupCard(
    group: Group,
    viewModel: FinanceViewModel,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val userBalance = viewModel.getUserNetBalance(group, viewModel.defaultCurrency)
    val settlements = viewModel.calculateSettlements(group, viewModel.defaultCurrency)
    val totalBalance = group.expenses
        .filter { it.category != ExpenseCategories.SETTLEMENT && !it.title.contains("Settlement", ignoreCase = true) }
        .sumOf { 
            val amt = com.finance.splitup.data.FxRate.convert(
                it.amount, it.currency, viewModel.defaultCurrency, it.fxRateToEur
            )
            if (it.category == ExpenseCategories.INCOME || it.amount < 0) -kotlin.math.abs(amt) else kotlin.math.abs(amt)
        }
    val currencySymbol = Currencies.getSymbol(viewModel.defaultCurrency)

    val statusText = when {
        userBalance > 0.01 -> stringResource(
            R.string.groups_status_owed,
            "$currencySymbol${com.finance.splitup.data.LocaleFormats.fixed2(userBalance)}"
        )
        userBalance < -0.01 -> stringResource(
            R.string.groups_status_owe,
            "$currencySymbol${com.finance.splitup.data.LocaleFormats.fixed2(-userBalance)}"
        )
        settlements.isNotEmpty() -> stringResource(R.string.groups_status_peer)
        else -> stringResource(R.string.groups_status_settled)
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .graphicsLayer(alpha = if (group.isArchived) 0.7f else 1.0f),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (group.isArchived) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f) else MaterialTheme.colorScheme.surface
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = CircleShape,
                color = if (group.isArchived) MaterialTheme.colorScheme.outline.copy(alpha = 0.2f) else MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(44.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = when (group.type) {
                            "Trip" -> Icons.Rounded.Flight
                            "Roommates" -> Icons.Rounded.Home
                            "Dinner" -> Icons.Rounded.Restaurant
                            else -> Icons.Rounded.Groups
                        },
                        contentDescription = null,
                        tint = if (group.isArchived) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(text = group.name, style = SplitUpType.ItemTitle, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    if (group.isArchived) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                        ) {
                            Text(text = stringResource(R.string.groups_archived_badge), modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp), style = SplitUpType.MicroLabel, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(Icons.Rounded.Person, contentDescription = stringResource(R.string.groups_members_cd), modifier = Modifier.size(13.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(text = stringResource(R.string.groups_members_total, group.members.size, "$currencySymbol${com.finance.splitup.data.LocaleFormats.fixed2(totalBalance)}"), style = MaterialTheme.typography.bodySmall, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(modifier = Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    // One status pill per card. When you owe, tapping the pill opens
                    // settle up, so a second red "Settle Up" pill is not needed.
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = when {
                            userBalance > 0.01 -> EmeraldSuccess.copy(alpha = 0.15f)
                            userBalance < -0.01 -> CrimsonDanger.copy(alpha = 0.15f)
                            else -> MaterialTheme.colorScheme.surfaceVariant
                        },
                        modifier = if (userBalance < -0.01) {
                            Modifier.clickable(onClick = onClick)
                        } else {
                            Modifier
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            if (userBalance < -0.01) {
                                Icon(Icons.Rounded.Payments, contentDescription = null, modifier = Modifier.size(11.dp), tint = CrimsonDanger)
                            }
                            Text(
                                text = statusText,
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 11.sp,
                                color = when {
                                    userBalance > 0.01 -> EmeraldSuccess
                                    userBalance < -0.01 -> CrimsonDanger
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
            Icon(Icons.Rounded.ChevronRight, contentDescription = stringResource(R.string.groups_view_cd), tint = MaterialTheme.colorScheme.outline, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
fun JoinGroupDialog(
    onDismiss: () -> Unit,
    onJoin: (String) -> Unit
) {
    var groupIdInput by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(24.dp),
        tonalElevation = 6.dp,
        title = { Text(stringResource(R.string.groups_join_title), fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.groups_join_instruction))
                OutlinedTextField(
                    value = groupIdInput,
                    onValueChange = { groupIdInput = it },
                    label = { Text(stringResource(R.string.groups_group_id_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (groupIdInput.isNotBlank()) {
                        onJoin(groupIdInput.trim())
                    }
                }
            ) {
                Text(stringResource(R.string.groups_join_button))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.groups_cancel))
            }
        }
    )
}

@Preview(showBackground = true)
@Composable
fun ShimmerGroupCard() {
    val transition = rememberInfiniteTransition(label = "shimmerTransition")
    val alpha by transition.animateFloat(
        initialValue = 0.2f,
        targetValue = 0.7f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "shimmerAlpha"
    )

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .height(96.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = alpha)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha * 0.5f),
                modifier = Modifier.size(44.dp)
            ) {}
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha * 0.5f),
                    modifier = Modifier.width(140.dp).height(16.dp)
                ) {}
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha * 0.3f),
                    modifier = Modifier.width(90.dp).height(12.dp)
                ) {}
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
fun GroupsScreenPreview() {
    SplitUpTheme {
        val viewModel = remember { FinanceViewModel() }
        GroupsScreen(
            viewModel = viewModel,
            onNavigateToGroupDetail = {},
            onNavigateToCreateGroup = {},
            onNavigateToAddExpense = {}
        )
    }
}
