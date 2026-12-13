package com.finance.splitup.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.ui.draw.alpha
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.*
import androidx.compose.ui.res.stringResource
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.finance.splitup.data.ApprovalChangeFormatter
import com.finance.splitup.data.Currencies
import com.finance.splitup.data.ExpenseCategories
import com.finance.splitup.data.Group
import com.finance.splitup.data.SampleContacts
import com.finance.splitup.data.Settlement
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.isGranted
import com.google.accompanist.permissions.rememberPermissionState
import com.finance.splitup.ui.theme.*
import com.finance.splitup.viewmodel.FinanceViewModel
import com.finance.splitup.viewmodel.approveGroupRequest
import com.finance.splitup.viewmodel.rejectGroupRequest
import com.finance.splitup.viewmodel.recordSettlementPayment
import com.finance.splitup.viewmodel.withdrawMyRequest
import com.finance.splitup.viewmodel.refreshGroupApprovalRequests
import com.finance.splitup.viewmodel.withdrawApprovalRequests
import com.finance.splitup.viewmodel.sendSampleApprovalRequest
import java.util.Locale
import com.finance.splitup.data.UiMessage
import com.finance.splitup.ui.theme.SplitUpType

/** Finding #21: joined members and pending invitees are counted apart. */
internal fun memberCountLabel(joined: Int, invited: Int): String = buildString {
    append(if (joined == 1) "1 member" else "$joined members")
    if (invited > 0) append(" • $invited invited")
}

/** Joins names the way a person says them: "You and Akshaya". */
internal fun joinNameList(names: List<String>): String = when (names.size) {
    0 -> ""
    1 -> names.first()
    2 -> "${names[0]} and ${names[1]}"
    else -> names.dropLast(1).joinToString(", ") + " and " + names.last()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupDetailScreen(
    groupId: String,
    viewModel: FinanceViewModel,
    initialTab: Int = 0,
    onBack: () -> Unit,
    onNavigateToAddExpense: (String) -> Unit,
    onNavigateToEditGroupExpense: (String, String) -> Unit = { _, _ -> },
    onNavigateToReceiptScan: (String) -> Unit
) {
    val groups by viewModel.groups.collectAsState()
    val group = groups.find { it.id == groupId }

    DisposableEffect(groupId) {
        viewModel.refreshData()
        onDispose { }
    }

    if (group == null) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("Group Not Found") },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                        }
                    }
                )
            }
        ) { padding ->
            Box(modifier = Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text("This group no longer exists.")
            }
        }
        return
    }

    GroupDetailContent(
        group = group,
        viewModel = viewModel,
        initialTab = initialTab,
        onAddExpense = { onNavigateToAddExpense(group.id) },
        onEditGroupExpense = { gId, expId -> onNavigateToEditGroupExpense(gId, expId) },
        onScanReceipt = { onNavigateToReceiptScan(group.id) },
        onBack = onBack
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupDetailContent(
    group: Group,
    viewModel: FinanceViewModel,
    initialTab: Int = 0,
    onAddExpense: () -> Unit,
    onEditGroupExpense: (String, String) -> Unit = { _, _ -> },
    onScanReceipt: () -> Unit = {},
    onBack: (() -> Unit)? = null
) {
    val selfName = viewModel.currentUserName
    val selfEmail = viewModel.currentUserEmail
    val isOwner = remember(group, selfName, selfEmail) { viewModel.isGroupOwner(group) }
    val isPendingUser = remember(group, selfName, selfEmail, isOwner) {
        // The owner cannot be invited to their own group, even when another
        // account (or a leftover invite) carries the same display name. A
        // member cannot be invited either: a stale pending row that an older
        // client pushed back kept this banner on the phone that had joined.
        !isOwner && !com.finance.splitup.data.GroupIdentity.isJoinedMember(group, selfName, selfEmail) &&
            group.invitedMembers.any { viewModel.isUserMatch(it, selfName, selfEmail) }
    }
    var showAddMemberDialog by remember { mutableStateOf(false) }
    var showEditGroupDialog by remember { mutableStateOf(false) }
    var showDeleteGroupConfirmDialog by remember { mutableStateOf(false) }
    var showLeaveGroupConfirmDialog by remember { mutableStateOf(false) }
    var editingGroupExpense by remember { mutableStateOf<com.finance.splitup.data.GroupExpense?>(null) }
    var memberToRemove by remember { mutableStateOf<Pair<String, String>?>(null) }
    var selectedSettlementForPayment by remember { mutableStateOf<Settlement?>(null) }
    var customMemberForWhatsAppInvite by remember { mutableStateOf<String?>(null) }
    var showExportPreview by remember { mutableStateOf(false) }
    var expandedExpenseId by remember { mutableStateOf<String?>(null) }
    var showSettlementCelebration by remember { mutableStateOf(false) }
    var isSettlementPendingApproval by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var showQrDialog by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var showTransferDialog by remember { mutableStateOf(false) }
    // The invite link carries a single-use token. It is created when an invite
    // surface opens, never stored in the group.
    var inviteUrl by remember { mutableStateOf<String?>(null) }
    val joinRequestsByGroup by viewModel.joinRequests.collectAsState()
    val groupJoinRequests = joinRequestsByGroup[group.id].orEmpty()
    val inviteNeedsConnection = stringResource(com.finance.splitup.R.string.invite_needs_connection)
    val inviteBlockedText = stringResource(com.finance.splitup.R.string.invite_blocked_by_rules)
    val inviteCreateFailedText = stringResource(com.finance.splitup.R.string.invite_create_failed)

    // A refused write is not a connection problem, so say what really happened.
    fun inviteFailureText(failure: com.finance.splitup.data.InviteFailure): String = when (failure) {
        com.finance.splitup.data.InviteFailure.Permission -> inviteBlockedText
        com.finance.splitup.data.InviteFailure.Network -> inviteNeedsConnection
        else -> inviteCreateFailedText
    }

    LaunchedEffect(showQrDialog, customMemberForWhatsAppInvite) {
        if ((showQrDialog || customMemberForWhatsAppInvite != null) && inviteUrl == null) {
            viewModel.createInviteLink(group.id) { link, failure ->
                inviteUrl = link
                if (link == null) UiMessage.show(inviteFailureText(failure))
            }
        }
    }
    var selectedGroupTab by remember { mutableStateOf(initialTab) }
    val userProfile by viewModel.userProfile.collectAsState()
    val activityLogs by viewModel.getActivityLogs(group.id).collectAsState(initial = emptyList())
    val allPendingReqs by viewModel.pendingApprovalRequests.collectAsState()
    val groupPendingReqs = remember(allPendingReqs, group.id) {
        allPendingReqs.filter { it.groupId == group.id && it.status == "PENDING" }
    }
    // The signed-in user's OWN pending requests — shown so a requester can
    // see WHY their change hasn't taken effect yet.
    val myPendingReqs by viewModel.myPendingApprovalRequests.collectAsState()
    val myGroupPendingReqs = remember(myPendingReqs, group.id) {
        myPendingReqs.filter { it.groupId == group.id }
    }

    // Catch-up: pull this group's approval requests straight from the cloud
    // when the page opens, so the required approver always sees them here
    // even if the push notification and the global poll both missed them.
    LaunchedEffect(group.id) {
        if (isOwner) viewModel.loadJoinRequests(group.id)
        viewModel.refreshGroupApprovalRequests(group.id)
        // Also catch up the shared activity log (survives reinstalls,
        // shows other members' actions).
        viewModel.refreshGroupActivityLogs(group.id)
    }

    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val blinkAlpha = remember { Animatable(1f) }

    val groupCurrency = group.expenses.firstOrNull()?.currency ?: viewModel.defaultCurrency
    val netBalances = viewModel.calculateNetBalances(group, groupCurrency)
    val settlements = viewModel.calculateSettlements(group, groupCurrency)
    val totalSpent = group.expenses
        .filter { it.category != ExpenseCategories.SETTLEMENT && !it.title.contains("Settlement", ignoreCase = true) }
        .sumOf { 
            val amt = Currencies.convert(it.amount, it.currency, groupCurrency)
            if (it.category == ExpenseCategories.INCOME || it.amount < 0) -kotlin.math.abs(amt) else kotlin.math.abs(amt)
        }
    val currencySymbol = Currencies.getSymbol(groupCurrency)
    // Newest first, parsed chronologically (not raw cloud doc order, which
    // follows insertion order).
    val sortedGroupExpenses = remember(group.expenses) {
        group.expenses.sortedByDescending { exp ->
            com.finance.splitup.data.DateUtils.parseExpenseDate(exp.date)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(group.name, style = SplitUpType.ScreenSubtitle)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(Icons.Rounded.Person, contentDescription = "Members", modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            // Never print a raw Firebase id here: an older build
                            // stamped one into createdBy.
                            val creatorText = com.finance.splitup.data.GroupOwnership
                                .creatorLabel(group, viewModel.currentUserEmail, viewModel.currentUserName, viewModel.currentUid)
                                ?.let { "Created by $it" }
                            val subtitleText = listOfNotNull(
                                "${group.members.size}",
                                if (group.invitedMembers.isNotEmpty()) "${group.invitedMembers.size} invited" else null,
                                creatorText,
                                group.type
                            ).joinToString(" • ")
                            // The bar is one line tall: a wrapped subtitle was cut
                            // by the tab row at a large text setting (part-3 check,
                            // 11 Dec). One line with an ellipsis never overlaps.
                            Text(
                                subtitleText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                        }
                    }
                },
                actions = {
                    Box {
                        IconButton(onClick = { showMenu = true }) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = "More Options", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        DropdownMenu(
                            expanded = showMenu,
                            onDismissRequest = { showMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Edit Group") },
                                onClick = {
                                    showMenu = false
                                    showEditGroupDialog = true
                                },
                                leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) }
                            )
                            // #22: paying someone other than the next matched
                            // debtor is a secondary action, not a second button.
                            DropdownMenuItem(
                                text = { Text("Pay someone else") },
                                onClick = {
                                    showMenu = false
                                    val first = group.allMembers.firstOrNull() ?: "You"
                                    val second = group.allMembers.getOrNull(1) ?: first
                                    selectedSettlementForPayment = Settlement(from = first, to = second, amount = 0.0)
                                },
                                leadingIcon = { Icon(Icons.Rounded.Payment, contentDescription = null) }
                            )
                            // #28: invite actions grouped under one label.
                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                            DropdownMenuItem(
                                text = { Text("Invite", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) },
                                onClick = {},
                                enabled = false
                            )
                            DropdownMenuItem(
                                text = { Text("Share invite link") },
                                onClick = {
                                    showMenu = false
                                    viewModel.createInviteLink(group.id) { link, failure ->
                                        if (link == null) {
                                            UiMessage.show(inviteFailureText(failure))
                                        } else {
                                            val inviteText = "Join my SplitUp group '${group.name}'! Invite link: $link"
                                            val intent = Intent(Intent.ACTION_SEND).apply {
                                                type = "text/plain"
                                                putExtra(Intent.EXTRA_TEXT, inviteText)
                                            }
                                            context.startActivity(Intent.createChooser(intent, "Share Group Invite"))
                                        }
                                    }
                                },
                                leadingIcon = { Icon(Icons.Rounded.Share, contentDescription = null) }
                            )
                            DropdownMenuItem(
                                text = { Text("Show QR code") },
                                onClick = {
                                    showMenu = false
                                    showQrDialog = true
                                },
                                leadingIcon = { Icon(Icons.Rounded.QrCodeScanner, contentDescription = null) }
                            )
                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                            DropdownMenuItem(
                                text = { Text("Export", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) },
                                onClick = {},
                                enabled = false
                            )
                            DropdownMenuItem(
                                text = { Text("Export CSV") },
                                onClick = {
                                    showMenu = false
                                    try {
                                        val csvFile = com.finance.splitup.data.CsvExportImporter.exportGroupToCsv(context, group)
                                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", csvFile)
                                        val intent = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/csv"
                                            putExtra(Intent.EXTRA_SUBJECT, "Group Expenses CSV - ${group.name}")
                                            putExtra(Intent.EXTRA_STREAM, uri)
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(Intent.createChooser(intent, "Export Group Expenses CSV"))
                                    } catch (e: Exception) {
                                        UiMessage.show("CSV export error: ${e.localizedMessage}")
                                    }
                                },
                                leadingIcon = { Icon(Icons.Rounded.TableChart, contentDescription = null) }
                            )
                            DropdownMenuItem(
                                text = { Text("Export PDF") },
                                onClick = {
                                    showMenu = false
                                    showExportPreview = true
                                },
                                leadingIcon = { Icon(Icons.Rounded.PictureAsPdf, contentDescription = null) }
                            )
                            if (group.isArchived) {
                                DropdownMenuItem(
                                    text = { Text("Unarchive Group") },
                                    onClick = {
                                        showMenu = false
                                        viewModel.unarchiveGroup(group.id)
                                        UiMessage.show("Group '${group.name}' unarchived")
                                        onBack?.invoke()
                                    },
                                    leadingIcon = { Icon(Icons.Rounded.Unarchive, contentDescription = null) }
                                )
                            } else {
                                DropdownMenuItem(
                                    text = { Text("Archive Group") },
                                    onClick = {
                                        showMenu = false
                                        viewModel.archiveGroup(group.id)
                                        UiMessage.show("Group '${group.name}' archived")
                                        onBack?.invoke()
                                    },
                                    leadingIcon = { Icon(Icons.Rounded.Archive, contentDescription = null) }
                                )
                            }

                            if (!isOwner) {
                                // Gap #11: a member leaves; the group stays for
                                // the rest, and only the owner can delete it.
                                DropdownMenuItem(
                                    text = { Text("Leave Group", color = MaterialTheme.colorScheme.error) },
                                    onClick = {
                                        showMenu = false
                                        showLeaveGroupConfirmDialog = true
                                    },
                                    leadingIcon = { Icon(Icons.Rounded.ExitToApp, contentDescription = null, tint = MaterialTheme.colorScheme.error) }
                                )
                            } else {
                                DropdownMenuItem(
                                    text = { Text(stringResource(com.finance.splitup.R.string.group_menu_transfer)) },
                                    onClick = {
                                        showMenu = false
                                        showTransferDialog = true
                                    },
                                    leadingIcon = { Icon(Icons.Rounded.SwapHoriz, contentDescription = null) }
                                )
                                DropdownMenuItem(
                                    text = { Text("Delete Group", color = MaterialTheme.colorScheme.error) },
                                    onClick = {
                                        showMenu = false
                                        showDeleteGroupConfirmDialog = true
                                    },
                                    leadingIcon = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error) }
                                )
                            }
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onAddExpense()
                },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Add Expense")
            }
        }
    ) { innerPadding ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 12.dp, vertical = 2.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            // #25: keep the last row clear of the floating add button. The
            // button is 56dp with a 16dp margin; the extra room keeps the last
            // row, the Settle up button and the Owed to You pill scrollable above
            // it at a large text setting.
            contentPadding = PaddingValues(bottom = 112.dp)
        ) {
            if (isPendingUser) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Group Invitation Request 📩", style = SplitUpType.CardTitle, color = MaterialTheme.colorScheme.onTertiaryContainer)
                            Text("You were invited to join '${group.name}' by ${group.createdBy}. Accept to participate in group expenses and settlements.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        viewModel.acceptGroupInvitation(group.id)
                                    },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text("Accept Invitation", fontWeight = FontWeight.Bold)
                                }
                                OutlinedButton(
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        viewModel.declineGroupInvitation(group.id)
                                        if (onBack != null) onBack()
                                    },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text("Decline", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }

            if (isOwner && groupJoinRequests.isNotEmpty()) {
                item {
                    JoinRequestsCard(
                        requests = groupJoinRequests,
                        onAdd = { request -> viewModel.approveJoinRequest(request) },
                        onDismiss = { request -> viewModel.dismissJoinRequest(request) }
                    )
                }
            }

            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(22.dp)
                    ) {
                        Text("Total Group Expenses", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f))
                        AnimatedAmountText(
                            targetAmount = totalSpent,
                            currencySymbol = currencySymbol,
                            fontSize = 28.sp,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        HorizontalDivider(color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.2f))
                        Spacer(modifier = Modifier.height(14.dp))
                        val userBal = viewModel.getUserNetBalance(group)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = when {
                                    userBal > 0.01 -> EmeraldSuccess.copy(alpha = 0.2f)
                                    userBal < -0.01 -> MaterialTheme.colorScheme.surfaceVariant
                                    else -> EmeraldSuccess.copy(alpha = 0.2f)
                                }
                            ) {
                                Text(
                                    text = when {
                                        userBal > 0.01 -> "Overall: You are owed $currencySymbol${String.format(Locale.US, "%.2f", userBal)}"
                                        userBal < -0.01 -> "Overall: You owe $currencySymbol${String.format(Locale.US, "%.2f", -userBal)}"
                                        else -> "✨ All Square — You are fully settled up!"
                                    },
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    fontWeight = FontWeight.Bold,
                                    color = when {
                                        userBal > 0.01 -> EmeraldSuccess
                                        userBal < -0.01 -> CrimsonDanger
                                        else -> EmeraldSuccess
                                    }
                                )
                            }
                        }
                        // A converted balance names the day of the rate it used.
                        val balanceRateDate = com.finance.splitup.data.FxRate.frozenDateFor(group, groupCurrency)
                        if (balanceRateDate > 0L) {
                            Text(
                                "Exchange rate from ${com.finance.splitup.data.FxRate.label(balanceRateDate)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                            )
                        }
                    }
                }
            }

            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Member Balances Breakdown", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f))
                        netBalances.forEach { (member, bal) ->
                            val isSelf = com.finance.splitup.data.GroupIdentity.isMe(group, member, selfName, selfEmail)
                            val displayName = if (isSelf) "You" else formatNameToFirstAndLastInitial(member, selfName)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        coroutineScope.launch {
                                            listState.animateScrollToItem(if (isPendingUser) 4 else 3)
                                            for (i in 0 until 3) {
                                                blinkAlpha.animateTo(0.2f, animationSpec = tween(200))
                                                blinkAlpha.animateTo(1f, animationSpec = tween(200))
                                            }
                                        }
                                    }
                                    .padding(vertical = 2.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    MemberAvatar(name = member, size = 28.dp)
                                    Text(displayName, style = SplitUpType.ItemTitleMedium)
                                }
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = when {
                                        bal > 0.01 -> EmeraldSuccess.copy(alpha = 0.15f)
                                        bal < -0.01 -> CrimsonDanger.copy(alpha = 0.15f)
                                        else -> EmeraldSuccess.copy(alpha = 0.15f)
                                    }
                                ) {
                                    Text(text = when {
                                            bal > 0.01 -> "+$currencySymbol${String.format(Locale.US, "%.2f", bal)}"
                                            bal < -0.01 -> "-$currencySymbol${String.format(Locale.US, "%.2f", -bal)}"
                                            else -> "${currencySymbol}0.00"
                                        }, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp), style = SplitUpType.ChipLabel, color = when {
                                            bal > 0.01 -> EmeraldSuccess
                                            bal < -0.01 -> CrimsonDanger
                                            else -> EmeraldSuccess
                                        })
                                }
                            }
                        }
                    }
                }
            }

            item {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(0.dp)
                ) {
                    // #21: pending invitees have their own chips, so count
                    // them apart from the members who joined.
                    val joinedMembers = group.members.size
                    val invitedMembers = group.invitedMembers.size
                    Row(
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 36.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = memberCountLabel(joinedMembers, invitedMembers),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = { showAddMemberDialog = true },
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                        ) {
                            Icon(Icons.Rounded.PersonAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Add Member", style = SplitUpType.BodySmallAlt, maxLines = 1, softWrap = false)
                        }
                    }

                    val selfName = viewModel.currentUserName
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        group.members.forEachIndexed { index, member ->
                            val isSelf = com.finance.splitup.data.GroupIdentity.isMe(group, member, selfName, selfEmail, index)
                            val memberEmail = com.finance.splitup.data.GroupIdentity.emailOf(group, member, index)
                            // The creator is the owner ACCOUNT, not the first row whose
                            // name looks like the creator's (two namesakes, 10 Dec).
                            val isCreator = if (group.ownerEmail.isNotBlank() && memberEmail.isNotBlank()) {
                                memberEmail == group.ownerEmail.trim().lowercase()
                            } else {
                                val groupHasAddresses = group.memberEmails.any { it.contains('@') } ||
                                    group.ownerEmail.contains('@')
                                group.createdBy.isNotBlank() && (
                                    (if (groupHasAddresses) member == group.createdBy
                                    else member.equals(group.createdBy, ignoreCase = true)) ||
                                        (isSelf && group.createdBy == "You")
                                    )
                            }
                            // A namesake (same name, different account) must not
                            // disappear into self's label — disambiguate it with the
                            // paired address so the owner can tell the rows apart.
                            val namesakeNotSelf = !isSelf && selfName.isNotBlank() &&
                                member.equals(selfName, ignoreCase = true) && !member.equals("You", ignoreCase = true)
                            val namesakeHint = when {
                                !namesakeNotSelf -> ""
                                memberEmail.contains('@') -> memberEmail.substringBefore('@')
                                else -> "different account"
                            }
                            val chipLabel = when {
                                isSelf && isCreator -> "You (Creator)"
                                isSelf -> if (member == "You") "You" else "$member (You)"
                                isCreator && namesakeHint.isNotBlank() -> "$member (Creator · $namesakeHint)"
                                isCreator -> "$member (Creator)"
                                namesakeNotSelf -> if (namesakeHint.isNotBlank()) "$member · $namesakeHint" else member
                                else -> member
                            }

                            AssistChip(
                                onClick = {
                                    // Gap #11: only the owner can remove members.
                                    if (!isSelf && isOwner) {
                                        memberToRemove = Pair(member, memberEmail)
                                    }
                                },
                                label = { Text(chipLabel, fontWeight = FontWeight.Medium) },
                                leadingIcon = {
                                    MemberAvatar(name = member, size = 24.dp)
                                },
                                trailingIcon = if (!isSelf && isOwner) {
                                    {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Remove Member",
                                            modifier = Modifier
                                                .size(16.dp)
                                                .clickable {
                                                    memberToRemove = Pair(member, memberEmail)
                                                },
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                } else null,
                                shape = RoundedCornerShape(14.dp)
                            )
                        }
                        group.invitedMembers.forEachIndexed { index, member ->
                            val pendingEmail = com.finance.splitup.data.GroupIdentity.emailOf(group, member, group.members.size + index)

                            AssistChip(
                                onClick = {
                                    memberToRemove = Pair(member, pendingEmail)
                                },
                                label = { Text("$member (Pending)", fontWeight = FontWeight.Normal, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)) },
                                leadingIcon = {
                                    MemberAvatar(name = member, size = 24.dp, backgroundColor = MaterialTheme.colorScheme.surfaceVariant)
                                },
                                trailingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Remove Member",
                                        modifier = Modifier
                                            .size(16.dp)
                                            .clickable {
                                                memberToRemove = Pair(member, pendingEmail)
                                            },
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                },
                                shape = RoundedCornerShape(14.dp),
                                colors = AssistChipDefaults.assistChipColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                            )
                        }
                    }
                }
            }

            // Actionable approvals for the required approver, visible on the
            // DEFAULT tab too — the Activity Feed section below is tab-1-only
            // and was easy to miss.
            if (selectedGroupTab == 0 && groupPendingReqs.isNotEmpty()) {
                item {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text("Pending Approvals ✋", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = MaterialTheme.colorScheme.primary)
                }
                items(groupPendingReqs, key = { "top_req_${it.id}" }) { req ->
                    PendingApprovalCard(req = req, group = group, viewModel = viewModel)
                }
            }

            item {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    SegmentedButton(
                        selected = selectedGroupTab == 0,
                        onClick = { selectedGroupTab = 0 },
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
                    ) {
                        Text("Expenses & Settlements")
                    }
                    SegmentedButton(
                        selected = selectedGroupTab == 1,
                        onClick = { selectedGroupTab = 1 },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
                    ) {
                        Text("Activity Feed (${activityLogs.size})")
                    }
                }
            }

            if (selectedGroupTab == 0) {
                // #23: when everyone is square the hero card at the top
                // already says so, so this section does not repeat it.
                if (settlements.isNotEmpty()) {
                    item {
                        Spacer(modifier = Modifier.height(14.dp))
                        Text("Who Owes Whom?", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.alpha(blinkAlpha.value))
                        // These amounts are converted too, so show the rate date.
                        val settlementRateDate = com.finance.splitup.data.FxRate.frozenDateFor(group, groupCurrency)
                        if (settlementRateDate > 0L) {
                            Text(
                                "Exchange rate from ${com.finance.splitup.data.FxRate.label(settlementRateDate)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                    }

                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    selectedSettlementForPayment = settlements.firstOrNull()
                                },
                                modifier = Modifier.fillMaxWidth().height(44.dp),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                            ) {
                                Icon(Icons.Rounded.Handshake, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Settle up", style = SplitUpType.BadgeLabel)
                            }
                        }
                    }

                    items(settlements, key = { "${it.from}_${it.to}_${it.amount}" }) { settlement ->
                        val isMyDebt = settlement.from == "You" || settlement.from.equals(selfName, ignoreCase = true)
                        val isOwedToMe = settlement.to == "You" || settlement.to.equals(selfName, ignoreCase = true)

                        Card(
                            modifier = Modifier
                                .animateItem()
                                .fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = when {
                                    isMyDebt -> CrimsonDanger.copy(alpha = 0.12f)
                                    isOwedToMe -> EmeraldSuccess.copy(alpha = 0.12f)
                                    else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
                                }
                            ),
                            border = BorderStroke(
                                1.dp,
                                when {
                                    isMyDebt -> CrimsonDanger.copy(alpha = 0.5f)
                                    isOwedToMe -> EmeraldSuccess.copy(alpha = 0.5f)
                                    else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f)
                                }
                            )
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        MemberAvatar(name = settlement.from, size = 38.dp)
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                                contentDescription = null,
                                                tint = if (isMyDebt) CrimsonDanger else if (isOwedToMe) EmeraldSuccess else MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = if (isMyDebt) CrimsonDanger.copy(alpha = 0.12f) else if (isOwedToMe) EmeraldSuccess.copy(alpha = 0.12f) else MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                                            ) {
                                                Text(text = "$currencySymbol${String.format(Locale.US, "%.2f", settlement.amount)}", modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = SplitUpType.ChipLabel, color = if (isMyDebt) CrimsonDanger else if (isOwedToMe) EmeraldSuccess else MaterialTheme.colorScheme.primary)
                                            }
                                        }
                                        MemberAvatar(name = settlement.to, size = 38.dp)
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(text = "${formatNameToFirstAndLastInitial(settlement.from, selfName)} → ${formatNameToFirstAndLastInitial(settlement.to, selfName)}", style = SplitUpType.ItemTitle, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = when {
                                                isMyDebt -> CrimsonDanger.copy(alpha = 0.12f)
                                                isOwedToMe -> EmeraldSuccess.copy(alpha = 0.12f)
                                                else -> MaterialTheme.colorScheme.surfaceVariant
                                            }
                                        ) {
                                            Text(
                                                text = when {
                                                    isMyDebt -> "You Owe"
                                                    isOwedToMe -> "Owed to You"
                                                    else -> "Peer Transfer"
                                                },
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = when {
                                                    isMyDebt -> CrimsonDanger
                                                    isOwedToMe -> EmeraldSuccess
                                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                                }
                                            )
                                        }
                                    }
                                }
                                if (isMyDebt) {
                                    Button(
                                        onClick = {
                                            selectedSettlementForPayment = settlement
                                        },
                                        modifier = Modifier.fillMaxWidth().height(42.dp),
                                        shape = RoundedCornerShape(10.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MaterialTheme.colorScheme.primary,
                                            contentColor = MaterialTheme.colorScheme.onPrimary
                                        )
                                    ) {
                                        Icon(Icons.Rounded.Payment, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Settle up", style = SplitUpType.BadgeLabel)
                                    }
                                } else if (isOwedToMe) {
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = EmeraldSuccess.copy(alpha = 0.15f),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(Icons.Rounded.Info, contentDescription = null, modifier = Modifier.size(16.dp), tint = EmeraldSuccess)
                                            Text(
                                                text = "Pending payment from ${formatNameToFirstAndLastInitial(settlement.from, selfName)} • Owed to you",
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = EmeraldSuccess
                                            )
                                        }
                                    }
                                } else {
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(Icons.Rounded.Info, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Text(
                                                text = "Transfer between members • No action required from you",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (myGroupPendingReqs.isNotEmpty()) {
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.6f)
                            )
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                myGroupPendingReqs.forEach { pendingReq ->
                                    val what = when (pendingReq.requestType) {
                                        "EXPENSE_EDIT" -> "edited expense"
                                        "EXPENSE_DELETE" -> "delete request"
                                        "SETTLEMENT_RECORD" -> "recorded settlement"
                                        else -> "change"
                                    }
                                    val approver = if (pendingReq.ownerName.isBlank()) "the group owner" else pendingReq.ownerName
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text("⏳", fontSize = 16.sp)
                                        Text(
                                            text = "Your $what is awaiting approval from $approver.",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                                            modifier = Modifier.weight(1f)
                                        )
                                        // A request sent by mistake must be
                                        // cancellable by the sender.
                                        OutlinedButton(
                                            onClick = { viewModel.withdrawMyRequest(pendingReq) },
                                            modifier = Modifier.height(30.dp),
                                            shape = RoundedCornerShape(8.dp),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                                        ) {
                                            Text("Withdraw", style = SplitUpType.ChipLabel)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text("Expense History", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                }

                if (group.expenses.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("No shared expenses yet. Tap + to add the first expense.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                } else {
                    items(sortedGroupExpenses, key = { it.id }) { expense ->
                        val detectedCat = detectCategoryFromTitle(expense.title)
                        val categoryIcon = when (detectedCat) {
                            com.finance.splitup.data.ExpenseCategories.FOOD -> Icons.Rounded.Restaurant
                            com.finance.splitup.data.ExpenseCategories.TRANSPORT -> Icons.Rounded.DirectionsCar
                            com.finance.splitup.data.ExpenseCategories.SHOPPING -> Icons.Rounded.ShoppingBag
                            com.finance.splitup.data.ExpenseCategories.BILLS -> Icons.AutoMirrored.Rounded.ReceiptLong
                            com.finance.splitup.data.ExpenseCategories.ENTERTAINMENT -> Icons.Rounded.Movie
                            else -> Icons.Rounded.Category
                        }

                        val isExpanded = expandedExpenseId == expense.id
                        val isCustomSplit = expense.splitMode == "CUSTOM"
                        val isSettlement = expense.category == ExpenseCategories.SETTLEMENT || expense.title.contains("Settlement", ignoreCase = true)

                        val isPayer = com.finance.splitup.data.GroupIdentity.isMe(group, expense.paidBy, selfName, selfEmail)

                        val myShare: Double = if (isCustomSplit && expense.memberSplits.isNotEmpty()) {
                            expense.memberSplits.entries.firstOrNull { 
                                it.key == "You" || it.key.equals("You", ignoreCase = true) || (selfName.isNotBlank() && it.key.equals(selfName, ignoreCase = true)) 
                            }?.value ?: 0.0
                        } else {
                            val isInSplit = expense.splitAmong.any { 
                                it == "You" || it.equals("You", ignoreCase = true) || (selfName.isNotBlank() && it.equals(selfName, ignoreCase = true)) 
                            }
                            if (isInSplit && expense.splitAmong.isNotEmpty()) expense.amount / expense.splitAmong.size else 0.0
                        }

                        val currencySym = Currencies.getSymbol(expense.currency)

                        SwipeableItemContainer(
                            onDelete = { viewModel.deleteGroupExpense(group.id, expense.id) },
                            onEdit = { onEditGroupExpense(group.id, expense.id) },
                            modifier = Modifier.animateItem()
                        ) {
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        expandedExpenseId = if (isExpanded) null else expense.id
                                    },
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f))
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .animateContentSize(animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow))
                                        .padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            modifier = Modifier.weight(1f),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            Surface(
                                                shape = CircleShape,
                                                color = MaterialTheme.colorScheme.primaryContainer,
                                                modifier = Modifier.size(38.dp)
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    Icon(imageVector = categoryIcon, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                                                }
                                            }
                                            Column {
                                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    Text(selfAwarePaymentTitle(expense.title, selfName), style = SplitUpType.CardTitle, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                                    if (isCustomSplit) {
                                                        Surface(
                                                            shape = RoundedCornerShape(6.dp),
                                                            color = MaterialTheme.colorScheme.tertiaryContainer
                                                        ) {
                                                            Text(text = "Custom", modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp), style = SplitUpType.MicroLabel, color = MaterialTheme.colorScheme.onTertiaryContainer)
                                                        }
                                                    }
                                                    // This expense has a change the group owner still has to approve —
                                                    // the requester sees WHY it hasn't applied yet.
                                                    myGroupPendingReqs.firstOrNull { it.targetId == expense.id }?.let { pendingReq ->
                                                        Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                                                            Text(
                                                                text = if (pendingReq.requestType == "EXPENSE_DELETE") "⏳ Delete pending approval" else "⏳ Edit pending approval",
                                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                                style = SplitUpType.MicroLabel,
                                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                                            )
                                                        }
                                                    }
                                                }
                                                Spacer(modifier = Modifier.height(2.dp))
                                                val formattedPaidBy = formatNameToFirstAndLastInitial(expense.paidBy, selfName)
                                                // #68: one participant means the payer
                                                // covers the whole amount; say that
                                                // instead of a bare "Split: You".
                                                val splitMembers = if (isCustomSplit && expense.memberSplits.isNotEmpty()) {
                                                    expense.memberSplits.keys.toList()
                                                } else {
                                                    expense.splitAmong
                                                }
                                                val splitLabel = when {
                                                    splitMembers.isEmpty() -> null
                                                    splitMembers.size == 1 -> "Not split"
                                                    else -> "Split: " + joinNameList(
                                                        splitMembers.map { formatNameToFirstAndLastInitial(it, selfName) }.distinct()
                                                    )
                                                }
                                                Text(
                                                    text = listOfNotNull("Paid by $formattedPaidBy", splitLabel).joinToString(" • "),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    // No line cap: at a large text setting the
                                                    // "Split: …" part was cut (part-3 check).
                                                )
                                                val displayDate = com.finance.splitup.data.DateUtils.formatDisplayDate(expense.date)
                                                Text(
                                                    text = displayDate,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        }
                                        Column(horizontalAlignment = Alignment.End) {
                                            Text(text = "$currencySym${String.format(Locale.US, "%.2f", expense.amount)}", style = SplitUpType.CardTitle, color = when {
                                                    expense.category == ExpenseCategories.INCOME -> EmeraldSuccess
                                                    isSettlement -> MaterialTheme.colorScheme.primary
                                                    else -> CrimsonDanger
                                                })
                                            if (!isSettlement) {
                                                Surface(
                                                    shape = RoundedCornerShape(6.dp),
                                                    color = if (isPayer) EmeraldSuccess.copy(alpha = 0.12f) else MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f)
                                                ) {
                                                    Text(
                                                        text = if (isPayer) "You paid $currencySym${String.format(Locale.US, "%.2f", expense.amount)}" else "Your share: $currencySym${String.format(Locale.US, "%.2f", myShare)}",
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                        fontWeight = FontWeight.Bold,
                                                        fontSize = 11.sp,
                                                        color = if (isPayer) EmeraldSuccess else MaterialTheme.colorScheme.onSecondaryContainer
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        IconButton(
                                            onClick = {
                                                expandedExpenseId = if (isExpanded) null else expense.id
                                            },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                                contentDescription = if (isExpanded) "Hide breakdown" else "View itemized split",
                                                modifier = Modifier.size(22.dp),
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        Row {
                                            IconButton(onClick = { onEditGroupExpense(group.id, expense.id) }, modifier = Modifier.size(32.dp)) {
                                                Icon(Icons.Rounded.Edit, contentDescription = "Edit", tint = MaterialTheme.colorScheme.outline, modifier = Modifier.size(18.dp))
                                            }
                                            IconButton(onClick = { viewModel.deleteGroupExpense(group.id, expense.id) }, modifier = Modifier.size(32.dp)) {
                                                Icon(
                                                    imageVector = Icons.Rounded.DeleteOutline,
                                                    contentDescription = "Delete",
                                                    tint = MaterialTheme.colorScheme.error,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                    }

                                    AnimatedVisibility(
                                        visible = isExpanded,
                                        enter = expandVertically(animationSpec = tween(250)) + fadeIn(animationSpec = tween(250)),
                                        exit = shrinkVertically(animationSpec = tween(200)) + fadeOut(animationSpec = tween(150))
                                    ) {
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f), modifier = Modifier.padding(vertical = 2.dp))
                                        
                                        Column(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            if (expense.lineItems.isNotEmpty()) {
                                                ReceiptLineItemsBreakdownView(
                                                    lineItems = expense.lineItems,
                                                    currencySymbol = currencySym
                                                )
                                            }

                                            Text("Itemized Member Split Breakdown:", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            
                                            val memberShares: Map<String, Double> = if (isCustomSplit && expense.memberSplits.isNotEmpty()) {
                                                expense.memberSplits
                                            } else {
                                                val perPerson = if (expense.splitAmong.isNotEmpty()) expense.amount / expense.splitAmong.size else 0.0
                                                expense.splitAmong.associateWith { perPerson }
                                            }

                                            memberShares.forEach { (member, share) ->
                                                val isGuest = !group.members.any { it.equals(member, ignoreCase = true) || (member == "You" && it.equals(selfName, ignoreCase = true)) }
                                                val isMe = com.finance.splitup.data.GroupIdentity.isMe(group, member, selfName, selfEmail)
                                                val displayName = if (isMe) "You" else formatNameToFirstAndLastInitial(member, selfName)
                                                
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                        MemberAvatar(name = member, size = 22.dp)
                                                        Text(displayName, style = MaterialTheme.typography.bodyMedium, fontWeight = if (isMe) FontWeight.Bold else FontWeight.Normal)
                                                        if (isGuest) {
                                                            Surface(shape = RoundedCornerShape(4.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                                                                Text("Guest", modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp), fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                            }
                                                        }
                                                    }
                                                    Text(
                                                        text = "$currencySym${String.format(Locale.US, "%.2f", share)}",
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                item {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text("Group Activity Stream", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                }

                if (groupPendingReqs.isNotEmpty()) {
                    item {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text("Pending Approvals ✋", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = MaterialTheme.colorScheme.primary)
                    }
                    items(groupPendingReqs, key = { "req_${it.id}" }) { req ->
                        PendingApprovalCard(req = req, group = group, viewModel = viewModel)
                    }
                }

                if (activityLogs.isEmpty()) {
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                        ) {
                            Box(modifier = Modifier.padding(24.dp).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Text("No activity recorded yet for this group.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                } else {
                    items(activityLogs, key = { it.id }) { log ->
                        val logIcon = when (log.actionType) {
                            "MEMBER_ADDED" -> Icons.Rounded.PersonAdd
                            "MEMBER_REMOVED" -> Icons.Rounded.PersonRemove
                            "EXPENSE_ADDED" -> Icons.Rounded.AddCircle
                            "EXPENSE_DELETED" -> Icons.Rounded.Delete
                            "EXPENSE_UPDATED" -> Icons.Rounded.Edit
                            else -> Icons.Rounded.History
                        }
                        val timeFormatted = remember(log.timestamp) {
                            try {
                                val sdf = java.text.SimpleDateFormat("MMM dd, h:mm a", java.util.Locale.US)
                                sdf.format(java.util.Date(log.timestamp))
                            } catch (_: Exception) {
                                "Recently"
                            }
                        }
                        Card(
                            modifier = Modifier
                                .animateItem()
                                .fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(imageVector = logIcon, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(text = log.description, style = SplitUpType.ItemTitleMedium)
                                    Text(text = "By ${log.actorName} • $timeFormatted", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)

                                    // A delete stays undoable only while the
                                    // expense is still missing — once it is
                                    // back, the button would do nothing.
                                    val deletedAlreadyRestored = (log.actionType == "EXPENSE_DELETED" || log.actionType == "GROUP_EXPENSE_DELETED") &&
                                            log.referenceId.isNotBlank() && group.expenses.any { it.id == log.referenceId }
                                    val canUndo = !log.isUndone && !deletedAlreadyRestored && (
                                            log.payloadJson.isNotBlank() ||
                                                    (log.actionType == "EXPENSE_ADDED" && log.referenceId.isNotBlank() &&
                                                            group.expenses.any { it.id == log.referenceId })
                                            )
                                    if (canUndo) {
                                        Spacer(modifier = Modifier.height(6.dp))
                                        OutlinedButton(
                                            onClick = {
                                                if (log.actionType == "EXPENSE_ADDED" && log.referenceId.isNotBlank() && log.payloadJson.isBlank()) {
                                                    viewModel.deleteGroupExpense(group.id, log.referenceId)
                                                    UiMessage.show("Action undone!")
                                                } else {
                                                    viewModel.undoActivityLog(log)
                                                    // The restore prints its own name.
                                                    if (log.actionType != "EXPENSE_DELETED" && log.actionType != "GROUP_EXPENSE_DELETED") {
                                                        UiMessage.show("Action undone!")
                                                    }
                                                }
                                            },
                                            modifier = Modifier.height(30.dp),
                                            shape = RoundedCornerShape(8.dp),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                                        ) {
                                            Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = null, modifier = Modifier.size(14.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Undo", style = SplitUpType.ChipLabel)
                                        }
                                    } else if (log.isUndone) {
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text("Action Undone ↩️", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showEditGroupDialog) {
        EditGroupDetailsDialog(
            group = group,
            viewModel = viewModel,
            onDismiss = { showEditGroupDialog = false }
        )
    }

    if (editingGroupExpense != null) {
        EditGroupExpenseDialog(
            group = group,
            expense = editingGroupExpense!!,
            viewModel = viewModel,
            onDismiss = { editingGroupExpense = null }
        )
    }

    if (showQrDialog) {
        GroupQrCodeDialog(
            group = group,
            onDismiss = { showQrDialog = false },
            inviteUrl = inviteUrl
        )
    }

    if (showAddMemberDialog) {
        MemberSearchAndAddDialog(
            group = group,
            viewModel = viewModel,
            onDismiss = { showAddMemberDialog = false },
            onAddMember = { memberName, memberEmail, isPending, needsInviteLink ->
                viewModel.addGroupMember(group.id, memberName, memberEmail = memberEmail, isPending = isPending)
                showAddMemberDialog = false
                // Only a contact SplitUp does not know needs the WhatsApp link.
                // A registered account accepts in the app, so the "is not on
                // SplitUp yet" dialog would be false (QA two-phone, #16).
                if (isPending && needsInviteLink) {
                    customMemberForWhatsAppInvite = memberName
                }
            }
        )
    }

    if (showDeleteGroupConfirmDialog) {
        DeleteGroupConfirmDialog(
            group = group,
            viewModel = viewModel,
            onDeleted = { onBack?.invoke() },
            onDismiss = { showDeleteGroupConfirmDialog = false }
        )
    }

    if (customMemberForWhatsAppInvite != null) {
        WhatsAppInviteDialog(
            memberName = customMemberForWhatsAppInvite!!,
            groupName = group.name,
            groupId = group.id,
            onDismiss = { customMemberForWhatsAppInvite = null },
            inviteUrl = inviteUrl
        )
    }

    if (selectedSettlementForPayment != null) {
        SettlementPaymentDialog(
            group = group,
            viewModel = viewModel,
            settlement = selectedSettlementForPayment!!,
            currencySymbol = currencySymbol,
            onResult = { isPending ->
                isSettlementPendingApproval = isPending
                showSettlementCelebration = true
            },
            onDismiss = { selectedSettlementForPayment = null }
        )
    }

    // Portal-payment confirmation that survives the portal round trip: the
    // view model holds a PendingPortalPayment while PayPal/Venmo/Revolut/the
    // banking app is in the foreground (the activity may even be destroyed).
    // Shown only when the settlement dialog itself is not already displaying
    // its in-dialog confirmation card.
    val pendingPortal = viewModel.pendingPortalPayment.collectAsState().value
    if (pendingPortal != null && pendingPortal.groupId == group.id && selectedSettlementForPayment == null) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { viewModel.clearPendingPortalPayment() },
            title = {
                Text(
                    "Opened ${pendingPortal.portal} — did you send the payment?",
                    style = SplitUpType.SectionTitle
                )
            },
            text = {
                Text(
                    "${Currencies.getSymbol(pendingPortal.currency)}${String.format(java.util.Locale.US, "%.2f", pendingPortal.amount)} " +
                            "from ${if (isSelfDisplayName(pendingPortal.payer, selfName, selfEmail)) "You" else pendingPortal.payer} to ${if (isSelfDisplayName(pendingPortal.payee, selfName, selfEmail)) "You" else pendingPortal.payee} in '${pendingPortal.groupName}'. " +
                            "Confirming records it (and asks ${pendingPortal.payee} to approve when required).",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(onClick = { viewModel.confirmPendingPortalPayment() }) {
                    Text("Yes, record it ✓")
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.clearPendingPortalPayment() }) {
                    Text("Not yet")
                }
            }
        )
    }

    if (showSettlementCelebration) {
        SettlementCelebrationDialog(
            isSettlementPendingApproval = isSettlementPendingApproval,
            onDismiss = { showSettlementCelebration = false }
        )
    }

    if (showTransferDialog) {
        OwnershipTransferDialog(
            group = group,
            selfUid = viewModel.currentUid,
            onDismiss = { showTransferDialog = false },
            onPick = { uid ->
                showTransferDialog = false
                viewModel.transferOwnership(group.id, uid) { _, message ->
                    UiMessage.show(message)
                }
            }
        )
    }

    if (showLeaveGroupConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showLeaveGroupConfirmDialog = false },
            title = { Text("Leave '${group.name}'?") },
            text = {
                Text(
                    "You will stop seeing this group and its expenses. The group and your recorded debts stay with the other members."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showLeaveGroupConfirmDialog = false
                    viewModel.leaveGroup(group.id)
                    onBack?.invoke()
                }) { Text("Leave Group", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showLeaveGroupConfirmDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (memberToRemove != null) {
        RemoveMemberConfirmDialog(
            group = group,
            member = memberToRemove!!,
            viewModel = viewModel,
            onDismiss = { memberToRemove = null }
        )
    }

    if (showExportPreview) {
        ExportPdfPreviewDialog(
            group = group,
            netBalances = netBalances,
            settlements = settlements,
            onDismiss = { showExportPreview = false },
            onConfirmExport = {
                try {
                    val pdfFile = com.finance.splitup.data.PdfGenerator.generateGroupStatementPdf(context, group, netBalances, settlements)
                    if (pdfFile != null) {
                        viewModel.postSystemNotification(
                            "PDF Statement Generated 📄",
                            "Group statement for '${group.name}' is ready to view.",
                            com.finance.splitup.viewmodel.FinanceViewModel.CHANNEL_EXPORTS_INSIGHTS
                        )
                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", pdfFile)
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "application/pdf"
                            putExtra(Intent.EXTRA_SUBJECT, "Group Statement PDF - ${group.name}")
                            putExtra(Intent.EXTRA_STREAM, uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(Intent.createChooser(intent, "Export Group PDF Statement"))
                    } else {
                        UiMessage.show("Failed to generate group statement PDF")
                    }
                } catch (e: Exception) {
                    UiMessage.show("PDF export failed: ${e.localizedMessage}")
                }
            }
        )
    }
}

/** Owner side of the invite: one tap adds the member, one tap dismisses. */
@Composable
private fun JoinRequestsCard(
    requests: List<com.finance.splitup.data.JoinRequest>,
    onAdd: (com.finance.splitup.data.JoinRequest) -> Unit,
    onDismiss: (com.finance.splitup.data.JoinRequest) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            requests.forEach { request ->
                val label = request.name.ifBlank { request.email }
                Text(
                    text = stringResource(com.finance.splitup.R.string.join_request_title, label),
                    style = SplitUpType.CardTitle,
                    color = MaterialTheme.colorScheme.onTertiaryContainer
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { onAdd(request) },
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(stringResource(com.finance.splitup.R.string.join_request_add))
                    }
                    TextButton(onClick = { onDismiss(request) }) {
                        Text(stringResource(com.finance.splitup.R.string.join_request_dismiss))
                    }
                }
            }
        }
    }
}

/**
 * Picks the next owner by ACCOUNT ID. A display name is not an identity, so the
 * list shows the account behind each row and a group without ids is refused.
 */
@Composable
private fun OwnershipTransferDialog(
    group: Group,
    selfUid: String,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit
) {
    val members = remember(group, selfUid) { com.finance.splitup.data.GroupMembers.of(group) }
    val rows = remember(members, selfUid) {
        members.filter { com.finance.splitup.data.GroupMembers.canOwn(it, selfUid) }
    }
    val unmapped = remember(members) { com.finance.splitup.data.GroupMembers.unmapped(members) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(com.finance.splitup.R.string.transfer_title, group.name)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(com.finance.splitup.R.string.transfer_body))
                if (rows.isEmpty()) {
                    // Three reasons, three sentences: nobody has an address, an
                    // older group has no account ids at all, or the invited
                    // member has not joined with an account yet.
                    Text(
                        stringResource(
                            when {
                                unmapped.isEmpty() -> com.finance.splitup.R.string.transfer_no_member
                                group.memberAccounts.isEmpty() -> com.finance.splitup.R.string.transfer_unmapped
                                else -> com.finance.splitup.R.string.transfer_no_id_yet
                            }
                        ),
                        color = MaterialTheme.colorScheme.error
                    )
                }
                rows.forEach { member ->
                    TextButton(onClick = { onPick(member.uid) }) {
                        Text("${member.name} · ${member.email}")
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(com.finance.splitup.R.string.invite_preview_cancel))
            }
        }
    )
}
