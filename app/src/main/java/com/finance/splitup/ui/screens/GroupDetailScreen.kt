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
import java.util.Locale
import com.finance.splitup.data.UiMessage
import com.finance.splitup.ui.theme.SplitUpType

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
    val isPendingUser = remember(group, selfName, selfEmail) {
        group.pendingMembers.any { viewModel.isUserMatch(it, selfName, selfEmail) }
    }
    var showAddMemberDialog by remember { mutableStateOf(false) }
    var showEditGroupDialog by remember { mutableStateOf(false) }
    var showDeleteGroupConfirmDialog by remember { mutableStateOf(false) }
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
                            val selfName = viewModel.currentUserName
                            val creatorText = if (group.createdBy.isNotBlank()) {
                                if (group.createdBy.equals(selfName, ignoreCase = true) || group.createdBy == "You") "Created by You" else "Created by ${group.createdBy}"
                            } else null
                            val subtitleText = listOfNotNull("${group.members.size}", creatorText, group.type).joinToString(" • ")
                            Text(subtitleText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                            DropdownMenuItem(
                                text = { Text("QR Invite") },
                                onClick = {
                                    showMenu = false
                                    showQrDialog = true
                                },
                                leadingIcon = { Icon(Icons.Rounded.QrCodeScanner, contentDescription = null) }
                            )
                            DropdownMenuItem(
                                text = { Text("Share") },
                                onClick = {
                                    showMenu = false
                                    val inviteText = "Join my SplitUp group '${group.name}'! Invite link: https://splitupfin.vercel.app/invite?groupId=${group.id}"
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, inviteText)
                                    }
                                    context.startActivity(Intent.createChooser(intent, "Share Group Invite"))
                                },
                                leadingIcon = { Icon(Icons.Rounded.Share, contentDescription = null) }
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
            contentPadding = PaddingValues(bottom = 32.dp)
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
                            Text("Net Status", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f))
                        netBalances.forEach { (member, bal) ->
                            val isSelf = member == "You" || member.equals(selfName, ignoreCase = true)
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
                    Row(
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 36.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Members (${group.members.size})",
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
                            val isSelf = member == "You" || member.equals(selfName, ignoreCase = true)
                            val isCreator = group.createdBy.isNotBlank() && (member.equals(group.createdBy, ignoreCase = true) || (isSelf && group.createdBy == "You"))
                            val chipLabel = when {
                                isSelf && isCreator -> "You (Creator)"
                                isSelf -> if (member == "You") "You" else "$member (You)"
                                isCreator -> "$member (Creator)"
                                else -> member
                            }
                            val memberEmail = group.memberEmails.find { email ->
                                val emailLower = email.lowercase().trim()
                                val prefix = emailLower.substringBefore("@").replace(".", "")
                                val nameClean = member.lowercase().replace(" ", "").replace(".", "")
                                emailLower == nameClean || prefix == nameClean
                            } ?: if (group.memberEmails.size == group.members.size + group.pendingMembers.size) group.memberEmails.getOrNull(index) ?: "" else group.memberEmails.getOrNull(index) ?: ""

                            AssistChip(
                                onClick = {
                                    if (!isSelf) {
                                        memberToRemove = Pair(member, memberEmail)
                                    }
                                },
                                label = { Text(chipLabel, fontWeight = FontWeight.Medium) },
                                leadingIcon = {
                                    MemberAvatar(name = member, size = 24.dp)
                                },
                                trailingIcon = if (!isSelf) {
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
                        group.pendingMembers.forEachIndexed { index, member ->
                            val pendingEmail = group.memberEmails.find { email ->
                                val emailLower = email.lowercase().trim()
                                val prefix = emailLower.substringBefore("@").replace(".", "")
                                val nameClean = member.lowercase().replace(" ", "").replace(".", "")
                                emailLower == nameClean || prefix == nameClean
                            } ?: if (group.memberEmails.size == group.members.size + group.pendingMembers.size) group.memberEmails.getOrNull(group.members.size + index) ?: "" else ""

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
                item {
                    Spacer(modifier = Modifier.height(14.dp))
                    Text("Who Owes Whom?", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.alpha(blinkAlpha.value))
                    Spacer(modifier = Modifier.height(8.dp))
                }

                if (settlements.isEmpty()) {
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = EmeraldSuccess.copy(alpha = 0.15f))
                        ) {
                            Box(modifier = Modifier.padding(24.dp).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Text("✨ All Members Are Fully Settled Up! 🎉", style = SplitUpType.RowTitle, color = EmeraldSuccess)
                            }
                        }
                    }
                } else {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    selectedSettlementForPayment = settlements.firstOrNull()
                                },
                                modifier = Modifier.weight(1f).height(44.dp),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                            ) {
                                Icon(Icons.Rounded.Handshake, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Settle Up", style = SplitUpType.BadgeLabel)
                            }
                            OutlinedButton(
                                onClick = {
                                    val first = group.allMembers.firstOrNull() ?: "You"
                                    val second = group.allMembers.getOrNull(1) ?: first
                                    selectedSettlementForPayment = Settlement(from = first, to = second, amount = 0.0)
                                },
                                modifier = Modifier.weight(1f).height(44.dp),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Rounded.Payment, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Pay Member", style = SplitUpType.BadgeLabel)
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
                                        Text("Settle Up Now", style = SplitUpType.BadgeLabel)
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
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("⏳", fontSize = 16.sp)
                                Text(
                                    text = if (myGroupPendingReqs.size == 1)
                                        "Your ${when (myGroupPendingReqs.first().requestType) {
                                            "EXPENSE_EDIT" -> "edited expense"
                                            "EXPENSE_DELETE" -> "delete request"
                                            "SETTLEMENT_RECORD" -> "recorded settlement"
                                            else -> "change"
                                        }} is awaiting approval from ${if (myGroupPendingReqs.first().ownerName.isBlank()) "the group owner" else myGroupPendingReqs.first().ownerName}."
                                    else
                                        "${myGroupPendingReqs.size} of your changes are awaiting approval.",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                )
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
                            Text("No shared expenses yet. Tap + or Scan Receipt to add one!", color = MaterialTheme.colorScheme.onSurfaceVariant)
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

                        val isPayer = expense.paidBy == "You" || expense.paidBy.equals("You", ignoreCase = true) || (selfName.isNotBlank() && expense.paidBy.equals(selfName, ignoreCase = true))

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
                                                val formattedSplit = expense.splitAmong.map { formatNameToFirstAndLastInitial(it, selfName) }.joinToString(", ")
                                                Text(
                                                    text = "Paid by $formattedPaidBy • Split: $formattedSplit",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 2,
                                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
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
                                                val isMe = member == "You" || member.equals(selfName, ignoreCase = true)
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

                                    val canUndo = !log.isUndone && (log.payloadJson.isNotBlank() || (log.actionType == "EXPENSE_ADDED" && log.referenceId.isNotBlank() && group.expenses.any { it.id == log.referenceId }))
                                    if (canUndo) {
                                        Spacer(modifier = Modifier.height(6.dp))
                                        OutlinedButton(
                                            onClick = {
                                                if (log.actionType == "EXPENSE_ADDED" && log.referenceId.isNotBlank() && log.payloadJson.isBlank()) {
                                                    viewModel.deleteGroupExpense(group.id, log.referenceId)
                                                } else {
                                                    viewModel.undoActivityLog(log)
                                                }
                                                UiMessage.show("Action undone!")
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
            groupId = group.id,
            expense = editingGroupExpense!!,
            viewModel = viewModel,
            onDismiss = { editingGroupExpense = null }
        )
    }

    if (showQrDialog) {
        GroupQrCodeDialog(
            group = group,
            onDismiss = { showQrDialog = false }
        )
    }

    if (showAddMemberDialog) {
        MemberSearchAndAddDialog(
            group = group,
            viewModel = viewModel,
            onDismiss = { showAddMemberDialog = false },
            onAddMember = { memberName, memberEmail, isPending ->
                viewModel.addGroupMember(group.id, memberName, memberEmail = memberEmail, isPending = isPending)
                showAddMemberDialog = false
                if (isPending) {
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
            onDismiss = { customMemberForWhatsAppInvite = null }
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
                            "from ${pendingPortal.payer} to ${pendingPortal.payee} in '${pendingPortal.groupName}'. " +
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

@OptIn(ExperimentalPermissionsApi::class)
@Composable
fun MemberSearchAndAddDialog(
    group: Group,
    viewModel: FinanceViewModel,
    onDismiss: () -> Unit,
    onAddMember: (String, String, Boolean) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    val context = LocalContext.current
    val contactPermissionState = rememberPermissionState(permission = android.Manifest.permission.READ_CONTACTS)
    val recentFriends by viewModel.recentFriends.collectAsState()
    var cloudSearchedContact by remember { mutableStateOf<com.finance.splitup.data.AppContact?>(null) }
    var isSearchingCloud by remember { mutableStateOf(false) }

    LaunchedEffect(searchQuery) {
        if (searchQuery.contains("@") && searchQuery.length > 3) {
            isSearchingCloud = true
            val cloudUser = viewModel.searchCloudUserByEmail(searchQuery)
            cloudSearchedContact = cloudUser
            isSearchingCloud = false
        } else {
            cloudSearchedContact = null
        }
    }

    val registeredCloudUsers by viewModel.registeredUsers.collectAsState()
    val registeredUserEmails by viewModel.registeredUserEmails.collectAsState()

    val allContacts = remember(contactPermissionState.status.isGranted, registeredCloudUsers, registeredUserEmails, searchQuery) {
        val deviceList = if (contactPermissionState.status.isGranted) {
            SampleContacts.loadDeviceContacts(context)
        } else {
            emptyList()
        }
        val deviceEmails = deviceList.map { it.email.lowercase() }.toSet()
        val registeredSet = registeredUserEmails + registeredCloudUsers.map { it.email.lowercase() }
        val visibleCloudUsers = if (searchQuery.isNotBlank()) {
            registeredCloudUsers.filter {
                it.name.contains(searchQuery, ignoreCase = true) ||
                        it.email.contains(searchQuery, ignoreCase = true)
            }
        } else {
            registeredCloudUsers.filter { it.email.lowercase() in deviceEmails }
        }
        val deviceListFiltered = if (searchQuery.isNotBlank()) {
            deviceList.filter {
                it.name.contains(searchQuery, ignoreCase = true) ||
                        it.email.contains(searchQuery, ignoreCase = true)
            }
        } else {
            deviceList
        }
        val combined = (deviceListFiltered + visibleCloudUsers).distinctBy { it.email.lowercase() }
        combined.map { contact ->
            val isRegistered = contact.isSplitUpMember ||
                    registeredSet.contains(contact.email.lowercase()) ||
                    contact.email.endsWith("@splitup.app") ||
                    contact.email.endsWith("@splitup.finance") ||
                    contact.email.contains("splitup")
            contact.copy(isSplitUpMember = isRegistered)
        }
    }

    val selfName = viewModel.currentUserName.lowercase()
    val selfEmail = viewModel.currentUserEmail.lowercase()
    val existingMembers = remember(group, selfName, selfEmail) {
        (group.members + group.pendingMembers + listOf("you", selfName)).map { it.lowercase() } + group.memberEmails.map { it.lowercase() } + listOf(selfEmail)
    }

    val recentFiltered = remember(recentFriends, existingMembers) {
        recentFriends.filter { !existingMembers.contains(it.name.lowercase()) && !existingMembers.contains(it.email.lowercase()) }
    }

    val filteredContacts = remember(searchQuery, existingMembers, allContacts) {
        val matches = if (searchQuery.isBlank()) {
            allContacts
        } else {
            allContacts.filter { contact ->
                contact.name.contains(searchQuery, ignoreCase = true) ||
                        contact.email.contains(searchQuery, ignoreCase = true)
            }
        }
        matches.sortedWith(
            compareByDescending<com.finance.splitup.data.AppContact> { contact ->
                existingMembers.contains(contact.name.lowercase()) || existingMembers.contains(contact.email.lowercase())
            }.thenByDescending { contact ->
                contact.isSplitUpMember
            }.thenBy { contact ->
                contact.name.lowercase()
            }
        )
    }

    val isExactMatch = filteredContacts.any { it.name.equals(searchQuery.trim(), ignoreCase = true) || it.email.equals(searchQuery.trim(), ignoreCase = true) }
    val isCustomSelfOrExisting = searchQuery.isNotBlank() && (
        existingMembers.contains(searchQuery.trim().lowercase()) ||
        searchQuery.trim().equals("you", ignoreCase = true) ||
        searchQuery.trim().equals(selfName, ignoreCase = true) ||
        (searchQuery.contains("@") && searchQuery.trim().lowercase() == selfEmail)
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("Add Group Member", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    label = { Text("Search by Name or Email...") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    trailingIcon = if (searchQuery.isNotEmpty()) {
                        {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Rounded.Clear, contentDescription = "Clear")
                            }
                        }
                    } else null,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )

                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (searchQuery.isNotBlank() && !isExactMatch && !isCustomSelfOrExisting) {
                        item {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        val name = searchQuery.trim()
                                        val email = if (name.contains("@")) name else "$name@splitup.app"
                                        onAddMember(name, email, false)
                                    },
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f))
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("➕ Add '${searchQuery.trim()}'", style = SplitUpType.RowTitle, color = MaterialTheme.colorScheme.onPrimaryContainer)
                                        Text("Tap to add as custom group member", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f))
                                    }
                                    Button(
                                        onClick = {
                                            val name = searchQuery.trim()
                                            val email = if (name.contains("@")) name else "$name@splitup.app"
                                            onAddMember(name, email, false)
                                        },
                                        modifier = Modifier.height(36.dp),
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Text("Add", style = SplitUpType.Caption)
                                    }
                                }
                            }
                        }
                    }
                    if (searchQuery.isBlank() && recentFiltered.isNotEmpty()) {
                        item {
                            Text("Recent Friends ⏱️", style = SplitUpType.ItemTitle, color = MaterialTheme.colorScheme.primary)
                        }
                        items(recentFiltered, key = { "recent_${it.email}" }) { contact ->
                            Surface(
                                modifier = Modifier
                                    .animateItem()
                                    .fillMaxWidth()
                                    .clickable {
                                        viewModel.addRecentFriend(contact.name, contact.email)
                                        onAddMember(contact.name, contact.email, true)
                                    },
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(contact.name, style = SplitUpType.RowTitle)
                                        Text("${contact.email} • Recent Friend", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Button(
                                        onClick = {
                                            viewModel.addRecentFriend(contact.name, contact.email)
                                            onAddMember(contact.name, contact.email, true)
                                        },
                                        modifier = Modifier.height(36.dp),
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Text("Invite", style = SplitUpType.Caption)
                                    }
                                }
                            }
                        }
                        if (!contactPermissionState.status.isGranted) {
                            item {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                                ) {
                                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Icon(Icons.Rounded.Contacts, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                            Text("Optional Contacts Access", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                        }
                                        Text(
                                            "Grant access to contacts to quickly select friends from your device address book.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        TextButton(
                                            onClick = {
                                                try {
                                                    contactPermissionState.launchPermissionRequest()
                                                } catch (_: Exception) {
                                                    val intent = android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                                        data = android.net.Uri.fromParts("package", context.packageName, null)
                                                    }
                                                    context.startActivity(intent)
                                                }
                                            }
                                        ) {
                                            Text("Grant Contacts Access")
                                        }
                                    }
                                }
                            }
                        }
                        item {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text("Device Contacts 📱", style = SplitUpType.ItemTitle, color = MaterialTheme.colorScheme.primary)
                        }
                    }

                    if (cloudSearchedContact != null) {
                        val isCloudUserSelfOrExisting = existingMembers.contains(cloudSearchedContact!!.name.lowercase()) || existingMembers.contains(cloudSearchedContact!!.email.lowercase())
                        item {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (!isCloudUserSelfOrExisting) {
                                            viewModel.addRecentFriend(cloudSearchedContact!!.name, cloudSearchedContact!!.email)
                                            onAddMember(cloudSearchedContact!!.name, cloudSearchedContact!!.email, true)
                                        }
                                    },
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("✨ Found on SplitUp: ${cloudSearchedContact!!.name}", style = SplitUpType.RowTitle)
                                        Text(cloudSearchedContact!!.email, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                                    }
                                    if (isCloudUserSelfOrExisting) {
                                        Text("Already in Group", style = SplitUpType.ChipLabel, color = MaterialTheme.colorScheme.onPrimaryContainer)
                                    } else {
                                        Button(
                                            onClick = {
                                                viewModel.addRecentFriend(cloudSearchedContact!!.name, cloudSearchedContact!!.email)
                                                onAddMember(cloudSearchedContact!!.name, cloudSearchedContact!!.email, true)
                                            },
                                            modifier = Modifier.height(36.dp),
                                            shape = RoundedCornerShape(8.dp)
                                        ) {
                                            Text("Invite", style = SplitUpType.Caption)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    items(filteredContacts, key = { it.email }) { contact ->
                        val isAlreadyMember = existingMembers.contains(contact.name.lowercase()) || existingMembers.contains(contact.email.lowercase())

                        val backgroundColor = when {
                            isAlreadyMember -> MaterialTheme.colorScheme.secondaryContainer
                            contact.isSplitUpMember -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                            else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                        }

                        Surface(
                            modifier = Modifier
                                .animateItem()
                                .fillMaxWidth()
                                .clickable {
                                    if (!isAlreadyMember) {
                                        if (contact.isSplitUpMember) {
                                            viewModel.addRecentFriend(contact.name, contact.email)
                                        }
                                        onAddMember(contact.name, contact.email, true)
                                    }
                                },
                            shape = RoundedCornerShape(12.dp),
                            color = backgroundColor,
                            border = if (contact.isSplitUpMember && !isAlreadyMember) {
                                BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f))
                            } else null
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(contact.name, style = SplitUpType.RowTitle)
                                        if (isAlreadyMember) {
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = com.finance.splitup.ui.theme.EmeraldSuccess.copy(alpha = 0.2f)
                                            ) {
                                                Text(
                                                    "Already in Group",
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = com.finance.splitup.ui.theme.EmeraldSuccess,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        } else if (contact.isSplitUpMember) {
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = MaterialTheme.colorScheme.primary
                                            ) {
                                                Text(
                                                    "On SplitUp ⚡",
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onPrimary,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        }
                                    }
                                    val subText = if (contact.isSplitUpMember) "On SplitUp • Sends Group Invitation" else "${contact.email} • Not on SplitUp (WhatsApp Invite)"
                                    Text(subText, style = MaterialTheme.typography.bodySmall, color = if (contact.isSplitUpMember && !isAlreadyMember) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if (isAlreadyMember) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = com.finance.splitup.ui.theme.EmeraldSuccess.copy(alpha = 0.2f)
                                    ) {
                                        Text(
                                            "Member",
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = com.finance.splitup.ui.theme.EmeraldSuccess,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                } else {
                                    Button(
                                        onClick = {
                                            if (contact.isSplitUpMember) {
                                                viewModel.addRecentFriend(contact.name, contact.email)
                                            }
                                            onAddMember(contact.name, contact.email, true)
                                        },
                                        modifier = Modifier.height(36.dp),
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Text("Invite", style = SplitUpType.Caption)
                                    }
                                }
                            }
                        }
                    }

                    if (searchQuery.isNotBlank() && !isExactMatch) {
                        item {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (!isCustomSelfOrExisting) {
                                            val customEmail = if (searchQuery.contains("@")) searchQuery.trim() else ""
                                            onAddMember(searchQuery.trim(), customEmail, true)
                                        }
                                    },
                                shape = RoundedCornerShape(12.dp),
                                color = if (isCustomSelfOrExisting) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Add '${searchQuery.trim()}'", style = SplitUpType.RowTitle, color = MaterialTheme.colorScheme.onPrimaryContainer)
                                        Text(if (isCustomSelfOrExisting) "Already in group / Cannot add yourself" else "Custom Member • Generates WhatsApp Invite", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f))
                                    }
                                    if (!isCustomSelfOrExisting) {
                                        Button(
                                            onClick = {
                                                val customEmail = if (searchQuery.contains("@")) searchQuery.trim() else ""
                                                onAddMember(searchQuery.trim(), customEmail, true)
                                            },
                                            modifier = Modifier.height(36.dp),
                                            shape = RoundedCornerShape(8.dp)
                                        ) {
                                            Text("Add & Invite", style = SplitUpType.Caption)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun GroupQrCodeDialog(
    group: Group,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val inviteUrl = "https://splitupfin.vercel.app/invite?groupId=${group.id}"
    val qrBitmap = remember(inviteUrl) {
        try {
            val writer = QRCodeWriter()
            val hints = mapOf<EncodeHintType, Any>(EncodeHintType.MARGIN to 1)
            val bitMatrix = writer.encode(inviteUrl, BarcodeFormat.QR_CODE, 256, 256, hints)
            val width = bitMatrix.width
            val height = bitMatrix.height
            val bmp = android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888)
            for (x in 0 until width) {
                for (y in 0 until height) {
                    val isSet = bitMatrix.get(x, y)
                    bmp.setPixel(x, y, if (isSet) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
                }
            }
            bmp
        } catch (_: Exception) {
            null
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Group Invite QR Code", fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Scan with Google Lens or Camera to join '${group.name}' in SplitUp:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = androidx.compose.ui.graphics.Color.White,
                    modifier = Modifier.size(200.dp).padding(8.dp),
                    shadowElevation = 4.dp
                ) {
                    if (qrBitmap != null) {
                        androidx.compose.foundation.Image(
                            bitmap = qrBitmap.asImageBitmap(),
                            contentDescription = "Group QR Code",
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("Failed to generate QR", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                            val clip = android.content.ClipData.newPlainText("Group Invite", inviteUrl)
                            clipboard.setPrimaryClip(clip)
                            UiMessage.show("Invite link copied to clipboard!")
                        }
                ) {
                    Column(
                        modifier = Modifier.padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = inviteUrl,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "🔗 Tap to copy invite link",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}

@Composable
fun ExportPdfPreviewDialog(
    group: Group,
    netBalances: Map<String, Double>,
    settlements: List<Settlement>,
    onDismiss: () -> Unit,
    onConfirmExport: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("PDF Statement Preview", style = SplitUpType.SectionTitle)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Live Preview Summary for '${group.name}':", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Active Members:", fontWeight = FontWeight.Medium)
                            Text("${group.allMembers.size} members", fontWeight = FontWeight.Bold)
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Pending Settlements:", fontWeight = FontWeight.Medium)
                            Text("${settlements.size} transfers", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
                Text("This will generate a formatted, printable PDF statement containing all expense breakdowns, balances, and optimized debt settlements.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onDismiss()
                    onConfirmExport()
                }
            ) {
                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Generate & Share PDF")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

private fun formatNameToFirstAndLastInitial(name: String, currentUserName: String = ""): String {
    if (name.isBlank()) return name
    if (name.equals("You", ignoreCase = true) || (currentUserName.isNotBlank() && name.equals(currentUserName, ignoreCase = true))) {
        return "You"
    }
    val parts = name.trim().split("\\s+".toRegex())
    if (parts.size == 1) return parts[0]
    val firstName = parts[0]
    val lastInitial = parts.last().first().uppercaseChar()
    return "$firstName $lastInitial."
}



/**
 * One actionable approval-request card: exact requested change, Approve and
 * Decline. Shared by the top-of-page section (default tab) and the Activity
 * Feed section so both always stay in sync.
 */
@Composable
fun PendingApprovalCard(
    req: com.finance.splitup.data.db.GroupApprovalRequestEntity,
    group: com.finance.splitup.data.Group,
    viewModel: com.finance.splitup.viewmodel.FinanceViewModel
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val reqText = if (req.requestType == "SETTLEMENT_RECORD") {
                try {
                    val exp = kotlinx.serialization.json.Json.decodeFromString(com.finance.splitup.data.GroupExpense.serializer(), req.payloadJson)
                    val sym = Currencies.getSymbol(exp.currency)
                    val amtStr = String.format(Locale.US, "%.2f", exp.amount)
                    "${req.requestedBy} sent payment of $sym$amtStr (Waiting for your approval)"
                } catch (_: Exception) {
                    "${req.requestedBy} sent a settlement payment"
                }
            } else {
                "${req.requestedBy} requested ${req.requestType.lowercase().replace("_", " ")}"
            }
            val reqBadge = if (req.requestType == "SETTLEMENT_RECORD") "SETTLEMENT" else req.requestType.replace("_", " ")

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(reqText, style = SplitUpType.ItemTitle, color = MaterialTheme.colorScheme.onTertiaryContainer, modifier = Modifier.weight(1f))
                Spacer(modifier = Modifier.width(6.dp))
                Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.primary) {
                    Text(reqBadge, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp), style = SplitUpType.MicroLabel, color = MaterialTheme.colorScheme.onPrimary)
                }
            }
            val changeLines = ApprovalChangeFormatter.changeLines(req, group)
            if (changeLines.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    changeLines.forEach { line ->
                        Text(
                            "• $line",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    }
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { viewModel.approveGroupRequest(req) },
                    modifier = Modifier.weight(1f).height(36.dp),
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldSuccess, contentColor = androidx.compose.ui.graphics.Color.White)
                ) {
                    Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(if (req.requestType == "SETTLEMENT_RECORD") "Confirm Receipt" else "Approve", style = SplitUpType.ChipLabel)
                }
                OutlinedButton(
                    onClick = { viewModel.rejectGroupRequest(req) },
                    modifier = Modifier.weight(1f).height(36.dp),
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = CrimsonDanger)
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Decline", style = SplitUpType.ChipLabel)
                }
            }
        }
    }
}
