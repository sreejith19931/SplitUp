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
import androidx.compose.ui.res.pluralStringResource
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
import com.finance.splitup.R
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
internal fun memberCountText(joinedLabel: String, invitedLabel: String?): String =
    if (invitedLabel == null) joinedLabel else "$joinedLabel • $invitedLabel"

@Composable
internal fun memberCountLabel(joined: Int, invited: Int): String {
    val joinedLabel = pluralStringResource(R.plurals.group_member_count, joined, joined)
    if (invited <= 0) return joinedLabel
    return memberCountText(joinedLabel, stringResource(R.string.group_invited_count, invited))
}

/** Joins names the way a person says them: "You and Akshaya". */
internal fun joinNameList(names: List<String>, andWord: String = "and"): String = when (names.size) {
    0 -> ""
    1 -> names.first()
    2 -> "${names[0]} $andWord ${names[1]}"
    else -> names.dropLast(1).joinToString(", ") + " $andWord " + names.last()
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
                    title = { Text(stringResource(com.finance.splitup.R.string.group_not_found_title)) },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(com.finance.splitup.R.string.group_back))
                        }
                    }
                )
            }
        ) { padding ->
            Box(modifier = Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(com.finance.splitup.R.string.group_not_found_body))
                    Spacer(modifier = Modifier.height(12.dp))
                    // The only way out used to be the system back gesture.
                    Button(onClick = onBack, shape = RoundedCornerShape(12.dp)) {
                        Text(stringResource(com.finance.splitup.R.string.group_back_to_groups))
                    }
                }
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
    var showArchiveGroupConfirmDialog by remember { mutableStateOf(false) }
    var memberToRemove by remember { mutableStateOf<Pair<String, String>?>(null) }
    var expensePendingDelete by remember { mutableStateOf<com.finance.splitup.data.GroupExpense?>(null) }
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
    val totalSpent = viewModel.calculateGroupMetricsUseCase.calculateTotalGroupSpent(group, groupCurrency)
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
                            Icon(Icons.Rounded.Person, contentDescription = stringResource(com.finance.splitup.R.string.group_members_cd), modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            // Never print a raw Firebase id here: an older build
                            // stamped one into createdBy.
                            val creatorText = com.finance.splitup.data.GroupOwnership
                                .creatorLabel(group, viewModel.currentUserEmail, viewModel.currentUserName, viewModel.currentUid)
                                ?.let { stringResource(com.finance.splitup.R.string.group_created_by, it) }
                            val subtitleText = listOfNotNull(
                                "${group.members.size}",
                                if (group.invitedMembers.isNotEmpty()) stringResource(com.finance.splitup.R.string.group_invited_count, group.invitedMembers.size) else null,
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
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(com.finance.splitup.R.string.group_back))
                        }
                    }
                },
                actions = {
                    Box {
                        IconButton(onClick = { showMenu = true }) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(com.finance.splitup.R.string.group_more_options), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        DropdownMenu(
                            expanded = showMenu,
                            onDismissRequest = { showMenu = false }
                        ) {
                            // Read at composition, not inside the click handlers, so
                            // the text follows a language change.
                            val shareInviteFormat = stringResource(com.finance.splitup.R.string.group_share_invite_message)
                            val shareInviteChooser = stringResource(com.finance.splitup.R.string.group_share_invite_chooser)
                            val csvSubjectFormat = stringResource(com.finance.splitup.R.string.group_export_csv_subject)
                            val csvChooser = stringResource(com.finance.splitup.R.string.group_export_csv_chooser)
                            val csvErrorFormat = stringResource(com.finance.splitup.R.string.group_export_csv_error)
                            val unarchivedFormat = stringResource(com.finance.splitup.R.string.group_unarchived)
                            if (isOwner) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(com.finance.splitup.R.string.group_edit_group)) },
                                    onClick = {
                                        showMenu = false
                                        showEditGroupDialog = true
                                    },
                                    leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) }
                                )
                            }
                            // #22: paying someone other than the next matched
                            // debtor is a secondary action, not a second button.
                            DropdownMenuItem(
                                text = { Text(stringResource(com.finance.splitup.R.string.group_pay_someone_else)) },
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
                                text = { Text(stringResource(com.finance.splitup.R.string.group_invite_section), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) },
                                onClick = {},
                                enabled = false
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(com.finance.splitup.R.string.group_share_invite_link)) },
                                onClick = {
                                    showMenu = false
                                    viewModel.createInviteLink(group.id) { link, failure ->
                                        if (link == null) {
                                            UiMessage.show(inviteFailureText(failure))
                                        } else {
                                            val inviteText = String.format(shareInviteFormat, group.name, link)
                                            val intent = Intent(Intent.ACTION_SEND).apply {
                                                type = "text/plain"
                                                putExtra(Intent.EXTRA_TEXT, inviteText)
                                            }
                                            context.startActivity(Intent.createChooser(intent, shareInviteChooser))
                                        }
                                    }
                                },
                                leadingIcon = { Icon(Icons.Rounded.Share, contentDescription = null) }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(com.finance.splitup.R.string.group_show_qr)) },
                                onClick = {
                                    showMenu = false
                                    showQrDialog = true
                                },
                                leadingIcon = { Icon(Icons.Rounded.QrCodeScanner, contentDescription = null) }
                            )
                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                            DropdownMenuItem(
                                text = { Text(stringResource(com.finance.splitup.R.string.group_export_section), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) },
                                onClick = {},
                                enabled = false
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(com.finance.splitup.R.string.group_export_csv)) },
                                onClick = {
                                    showMenu = false
                                    try {
                                        val csvFile = com.finance.splitup.data.CsvExportImporter.exportGroupToCsv(context, group)
                                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", csvFile)
                                        val intent = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/csv"
                                            putExtra(Intent.EXTRA_SUBJECT, String.format(csvSubjectFormat, group.name))
                                            putExtra(Intent.EXTRA_STREAM, uri)
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(Intent.createChooser(intent, csvChooser))
                                    } catch (e: Exception) {
                                        UiMessage.show(String.format(csvErrorFormat, e.localizedMessage))
                                    }
                                },
                                leadingIcon = { Icon(Icons.Rounded.TableChart, contentDescription = null) }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(com.finance.splitup.R.string.group_export_pdf)) },
                                onClick = {
                                    showMenu = false
                                    showExportPreview = true
                                },
                                leadingIcon = { Icon(Icons.Rounded.PictureAsPdf, contentDescription = null) }
                            )
                            if (isOwner) {
                                if (group.isArchived) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(com.finance.splitup.R.string.group_unarchive)) },
                                        onClick = {
                                            showMenu = false
                                            viewModel.unarchiveGroup(group.id)
                                            UiMessage.show(String.format(unarchivedFormat, group.name))
                                            onBack?.invoke()
                                        },
                                        leadingIcon = { Icon(Icons.Rounded.Unarchive, contentDescription = null) }
                                    )
                                } else {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(com.finance.splitup.R.string.group_archive)) },
                                        onClick = {
                                            showMenu = false
                                            // Ask first: like Leave, Delete and Transfer, so a stray
                                            // tap cannot silently take a group off the list.
                                            showArchiveGroupConfirmDialog = true
                                        },
                                        leadingIcon = { Icon(Icons.Rounded.Archive, contentDescription = null) }
                                    )
                                }
                            }

                            if (!isOwner) {
                                // Gap #11: a member leaves; the group stays for
                                // the rest, and only the owner can delete it.
                                DropdownMenuItem(
                                    text = { Text(stringResource(com.finance.splitup.R.string.group_leave), color = MaterialTheme.colorScheme.error) },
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
                                    text = { Text(stringResource(com.finance.splitup.R.string.group_delete), color = MaterialTheme.colorScheme.error) },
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
                Icon(Icons.Rounded.Add, contentDescription = stringResource(com.finance.splitup.R.string.group_add_expense_cd))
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
                            Text(stringResource(com.finance.splitup.R.string.group_invitation_title), style = SplitUpType.CardTitle, color = MaterialTheme.colorScheme.onTertiaryContainer)
                            Text(stringResource(com.finance.splitup.R.string.group_invitation_body, group.name, group.createdBy), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        viewModel.acceptGroupInvitation(group.id)
                                    },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text(stringResource(com.finance.splitup.R.string.group_accept_invitation), fontWeight = FontWeight.Bold)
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
                                    Text(stringResource(com.finance.splitup.R.string.group_decline), fontWeight = FontWeight.Bold)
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
                        Text(stringResource(com.finance.splitup.R.string.group_total_expenses), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f))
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
                                        userBal > 0.01 -> stringResource(com.finance.splitup.R.string.group_overall_owed, "$currencySymbol${com.finance.splitup.data.LocaleFormats.fixed2(userBal)}")
                                        userBal < -0.01 -> stringResource(com.finance.splitup.R.string.group_overall_owe, "$currencySymbol${com.finance.splitup.data.LocaleFormats.fixed2(-userBal)}")
                                        else -> stringResource(com.finance.splitup.R.string.group_all_square)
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
                                stringResource(com.finance.splitup.R.string.group_rate_from, com.finance.splitup.data.FxRate.displayLabel(balanceRateDate)),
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
                            Text(stringResource(com.finance.splitup.R.string.group_balances_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f))
                        netBalances.forEach { (member, bal) ->
                            val isSelf = com.finance.splitup.data.GroupIdentity.isMe(group, member, selfName, selfEmail)
                            val displayName = if (isSelf) stringResource(com.finance.splitup.R.string.group_you) else formatNameToFirstAndLastInitial(member, selfName)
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
                                            bal > 0.01 -> "+$currencySymbol${com.finance.splitup.data.LocaleFormats.fixed2(bal)}"
                                            bal < -0.01 -> "-$currencySymbol${com.finance.splitup.data.LocaleFormats.fixed2(-bal)}"
                                            else -> "$currencySymbol${com.finance.splitup.data.LocaleFormats.fixed2(0.0)}"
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
                            Text(stringResource(com.finance.splitup.R.string.group_add_member), style = SplitUpType.BodySmallAlt, maxLines = 1, softWrap = false)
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
                                else -> stringResource(com.finance.splitup.R.string.group_different_account)
                            }
                            val chipLabel = when {
                                isSelf && isCreator -> stringResource(com.finance.splitup.R.string.group_you_creator)
                                isSelf -> if (member == "You") stringResource(com.finance.splitup.R.string.group_you)
                                    else stringResource(com.finance.splitup.R.string.group_member_you, member)
                                isCreator && namesakeHint.isNotBlank() -> stringResource(com.finance.splitup.R.string.group_member_creator_hint, member, namesakeHint)
                                isCreator -> stringResource(com.finance.splitup.R.string.group_member_creator, member)
                                namesakeNotSelf -> if (namesakeHint.isNotBlank()) stringResource(com.finance.splitup.R.string.group_member_hint, member, namesakeHint) else member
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
                                            contentDescription = stringResource(com.finance.splitup.R.string.group_remove_member_cd),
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
                                label = { Text(stringResource(com.finance.splitup.R.string.group_member_pending, member), fontWeight = FontWeight.Normal, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)) },
                                leadingIcon = {
                                    MemberAvatar(name = member, size = 24.dp, backgroundColor = MaterialTheme.colorScheme.surfaceVariant)
                                },
                                trailingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = stringResource(com.finance.splitup.R.string.group_remove_member_cd),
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
                    Text(stringResource(com.finance.splitup.R.string.group_pending_approvals), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = MaterialTheme.colorScheme.primary)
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
                        Text(stringResource(com.finance.splitup.R.string.group_tab_expenses))
                    }
                    SegmentedButton(
                        selected = selectedGroupTab == 1,
                        onClick = { selectedGroupTab = 1 },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
                    ) {
                        Text(stringResource(com.finance.splitup.R.string.group_tab_activity, activityLogs.size))
                    }
                }
            }

            if (selectedGroupTab == 0) {
                // #23: when everyone is square the hero card at the top
                // already says so, so this section does not repeat it.
                if (settlements.isNotEmpty()) {
                    item {
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(stringResource(com.finance.splitup.R.string.group_who_owes_whom), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.alpha(blinkAlpha.value))
                        // These amounts are converted too, so show the rate date.
                        val settlementRateDate = com.finance.splitup.data.FxRate.frozenDateFor(group, groupCurrency)
                        if (settlementRateDate > 0L) {
                            Text(
                                stringResource(com.finance.splitup.R.string.group_rate_from, com.finance.splitup.data.FxRate.displayLabel(settlementRateDate)),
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
                                Text(stringResource(com.finance.splitup.R.string.group_settle_up), style = SplitUpType.BadgeLabel)
                            }
                        }
                    }

                    items(settlements, key = { "${it.from}_${it.to}_${it.amount}" }) { settlement ->
                        fun isSelfParty(party: String): Boolean =
                            party.equals("You", ignoreCase = true) ||
                                isSelfDisplayName(party, selfName, selfEmail) ||
                                (selfEmail.isNotBlank() && party.trim().equals(selfEmail, ignoreCase = true)) ||
                                com.finance.splitup.data.GroupIdentity.isMe(group, party, selfName, selfEmail)
                        val isMyDebt = isSelfParty(settlement.from)
                        val isOwedToMe = isSelfParty(settlement.to)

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
                                                Text(text = "$currencySymbol${com.finance.splitup.data.LocaleFormats.fixed2(settlement.amount)}", modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = SplitUpType.ChipLabel, color = if (isMyDebt) CrimsonDanger else if (isOwedToMe) EmeraldSuccess else MaterialTheme.colorScheme.primary)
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
                                                    isMyDebt -> stringResource(com.finance.splitup.R.string.group_you_owe)
                                                    isOwedToMe -> stringResource(com.finance.splitup.R.string.group_owed_to_you)
                                                    else -> stringResource(com.finance.splitup.R.string.group_peer_transfer)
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
                                        Text(stringResource(com.finance.splitup.R.string.group_settle_up), style = SplitUpType.BadgeLabel)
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
                                                text = stringResource(com.finance.splitup.R.string.group_pending_payment_from, formatNameToFirstAndLastInitial(settlement.from, selfName)),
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
                                                text = stringResource(com.finance.splitup.R.string.group_transfer_between_members),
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
                                        "EXPENSE_EDIT" -> stringResource(com.finance.splitup.R.string.group_request_edit)
                                        "EXPENSE_DELETE" -> stringResource(com.finance.splitup.R.string.group_request_delete)
                                        "SETTLEMENT_RECORD" -> stringResource(com.finance.splitup.R.string.group_request_settlement)
                                        else -> stringResource(com.finance.splitup.R.string.group_request_change)
                                    }
                                    val approver = if (pendingReq.ownerName.isBlank()) stringResource(com.finance.splitup.R.string.group_approver_owner) else pendingReq.ownerName
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text("⏳", fontSize = 16.sp)
                                        Text(
                                            text = stringResource(com.finance.splitup.R.string.group_request_awaiting, what, approver),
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
                                            Text(stringResource(com.finance.splitup.R.string.group_withdraw), style = SplitUpType.ChipLabel)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(stringResource(com.finance.splitup.R.string.group_expense_history), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                }

                if (group.expenses.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(stringResource(com.finance.splitup.R.string.group_no_expenses), color = MaterialTheme.colorScheme.onSurfaceVariant)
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

                        fun matchesSelfParty(party: String): Boolean =
                            party.equals("You", ignoreCase = true) ||
                                isSelfDisplayName(party, selfName, selfEmail) ||
                                (selfEmail.isNotBlank() && party.trim().equals(selfEmail, ignoreCase = true)) ||
                                com.finance.splitup.data.GroupIdentity.isMe(group, party, selfName, selfEmail)
                        val myShare: Double = if (isCustomSplit && expense.memberSplits.isNotEmpty()) {
                            expense.memberSplits.entries.firstOrNull { matchesSelfParty(it.key) }?.value ?: 0.0
                        } else {
                            val isInSplit = expense.splitAmong.any { matchesSelfParty(it) }
                            if (isInSplit && expense.splitAmong.isNotEmpty()) expense.amount / expense.splitAmong.size else 0.0
                        }

                        val currencySym = Currencies.getSymbol(expense.currency)

                        SwipeableItemContainer(
                            onDelete = { expensePendingDelete = expense },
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
                                                            Text(text = stringResource(com.finance.splitup.R.string.group_custom_split), modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp), style = SplitUpType.MicroLabel, color = MaterialTheme.colorScheme.onTertiaryContainer)
                                                        }
                                                    }
                                                    // This expense has a change the group owner still has to approve —
                                                    // the requester sees WHY it hasn't applied yet.
                                                    myGroupPendingReqs.firstOrNull { it.targetId == expense.id }?.let { pendingReq ->
                                                        Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                                                            Text(
                                                                text = if (pendingReq.requestType == "EXPENSE_DELETE") stringResource(com.finance.splitup.R.string.group_pending_delete) else stringResource(com.finance.splitup.R.string.group_pending_edit),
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
                                                    splitMembers.size == 1 -> stringResource(com.finance.splitup.R.string.group_not_split)
                                                    else -> stringResource(
                                                        com.finance.splitup.R.string.group_split_prefix,
                                                        joinNameList(
                                                            splitMembers.map { formatNameToFirstAndLastInitial(it, selfName) }.distinct(),
                                                            andWord = stringResource(com.finance.splitup.R.string.group_names_and)
                                                        )
                                                    )
                                                }
                                                Text(
                                                    text = listOfNotNull(
                                                        stringResource(com.finance.splitup.R.string.group_paid_by, formattedPaidBy),
                                                        splitLabel
                                                    ).joinToString(" • "),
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
                                            Text(text = "$currencySym${com.finance.splitup.data.LocaleFormats.fixed2(expense.amount)}", style = SplitUpType.CardTitle, color = when {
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
                                                        text = if (isPayer) stringResource(com.finance.splitup.R.string.group_you_paid, "$currencySym${com.finance.splitup.data.LocaleFormats.fixed2(expense.amount)}")
                                                        else stringResource(com.finance.splitup.R.string.group_your_share, "$currencySym${com.finance.splitup.data.LocaleFormats.fixed2(myShare)}"),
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
                                                contentDescription = if (isExpanded) stringResource(com.finance.splitup.R.string.group_hide_breakdown_cd) else stringResource(com.finance.splitup.R.string.group_view_split_cd),
                                                modifier = Modifier.size(22.dp),
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        Row {
                                            IconButton(onClick = { onEditGroupExpense(group.id, expense.id) }, modifier = Modifier.size(32.dp)) {
                                                Icon(Icons.Rounded.Edit, contentDescription = stringResource(com.finance.splitup.R.string.group_edit_cd), tint = MaterialTheme.colorScheme.outline, modifier = Modifier.size(18.dp))
                                            }
                                            IconButton(onClick = { expensePendingDelete = expense }, modifier = Modifier.size(32.dp)) {
                                                Icon(
                                                    imageVector = Icons.Rounded.DeleteOutline,
                                                    contentDescription = stringResource(com.finance.splitup.R.string.group_delete_cd),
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

                                            Text(stringResource(com.finance.splitup.R.string.group_itemized_breakdown), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            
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
                                                                Text(stringResource(com.finance.splitup.R.string.group_guest), modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp), fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                            }
                                                        }
                                                    }
                                                    Text(
                                                        text = "$currencySym${com.finance.splitup.data.LocaleFormats.fixed2(share)}",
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
                    Text(stringResource(com.finance.splitup.R.string.group_activity_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                }

                if (groupPendingReqs.isNotEmpty()) {
                    item {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(stringResource(com.finance.splitup.R.string.group_pending_approvals), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = MaterialTheme.colorScheme.primary)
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
                                Text(stringResource(com.finance.splitup.R.string.group_no_activity), color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                        val fallbackRecently = stringResource(com.finance.splitup.R.string.group_recently)
                        val undoneToast = stringResource(com.finance.splitup.R.string.group_action_undone_toast)
                        val timeFormatted = remember(log.timestamp) {
                            try {
                                val sdf = java.text.SimpleDateFormat("MMM dd, h:mm a", java.util.Locale.US)
                                sdf.format(java.util.Date(log.timestamp))
                            } catch (_: Exception) {
                                fallbackRecently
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
                                    Text(text = stringResource(com.finance.splitup.R.string.group_activity_by, log.actorName, timeFormatted), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)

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
                                                    UiMessage.show(undoneToast)
                                                } else {
                                                    viewModel.undoActivityLog(log)
                                                    // The restore prints its own name.
                                                    if (log.actionType != "EXPENSE_DELETED" && log.actionType != "GROUP_EXPENSE_DELETED") {
                                                        UiMessage.show(undoneToast)
                                                    }
                                                }
                                            },
                                            modifier = Modifier.height(30.dp),
                                            shape = RoundedCornerShape(8.dp),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                                        ) {
                                            Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = null, modifier = Modifier.size(14.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(stringResource(com.finance.splitup.R.string.group_undo), style = SplitUpType.ChipLabel)
                                        }
                                    } else if (log.isUndone) {
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(stringResource(com.finance.splitup.R.string.group_action_undone), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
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

    if (expensePendingDelete != null) {
        val pending = expensePendingDelete!!
        AlertDialog(
            onDismissRequest = { expensePendingDelete = null },
            title = { Text(stringResource(com.finance.splitup.R.string.u2_group_expense_delete_title), fontWeight = FontWeight.Bold) },
            text = { Text(stringResource(com.finance.splitup.R.string.u2_group_expense_delete_body, pending.title)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteGroupExpense(group.id, pending.id)
                    expensePendingDelete = null
                }) {
                    Text(stringResource(com.finance.splitup.R.string.u2_group_expense_delete_confirm), color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { expensePendingDelete = null }) {
                    Text(stringResource(com.finance.splitup.R.string.group_dialog_cancel))
                }
            }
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
                    stringResource(com.finance.splitup.R.string.group_portal_title, pendingPortal.portal),
                    style = SplitUpType.SectionTitle
                )
            },
            text = {
                Text(
                    stringResource(
                        com.finance.splitup.R.string.group_portal_body,
                        "${Currencies.getSymbol(pendingPortal.currency)}${com.finance.splitup.data.LocaleFormats.fixed2(pendingPortal.amount)}",
                        if (isSelfDisplayName(pendingPortal.payer, selfName, selfEmail)) stringResource(com.finance.splitup.R.string.group_you) else pendingPortal.payer,
                        if (isSelfDisplayName(pendingPortal.payee, selfName, selfEmail)) stringResource(com.finance.splitup.R.string.group_you) else pendingPortal.payee,
                        pendingPortal.groupName,
                        pendingPortal.payee
                    ),
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(onClick = { viewModel.confirmPendingPortalPayment() }) {
                    Text(stringResource(com.finance.splitup.R.string.group_confirm_record))
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.clearPendingPortalPayment() }) {
                    Text(stringResource(com.finance.splitup.R.string.group_not_yet))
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
            title = { Text(stringResource(com.finance.splitup.R.string.group_leave_title, group.name)) },
            text = {
                Text(stringResource(com.finance.splitup.R.string.group_leave_body))
            },
            confirmButton = {
                TextButton(onClick = {
                    showLeaveGroupConfirmDialog = false
                    viewModel.leaveGroup(group.id)
                    onBack?.invoke()
                }) { Text(stringResource(com.finance.splitup.R.string.group_leave), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showLeaveGroupConfirmDialog = false }) { Text(stringResource(com.finance.splitup.R.string.group_cancel)) }
            }
        )
    }

    if (showArchiveGroupConfirmDialog) {
        val archivedMessageFormat = stringResource(com.finance.splitup.R.string.group_archived)
        AlertDialog(
            onDismissRequest = { showArchiveGroupConfirmDialog = false },
            title = { Text(stringResource(com.finance.splitup.R.string.group_archive_title, group.name)) },
            text = {
                Text(stringResource(com.finance.splitup.R.string.group_archive_body))
            },
            confirmButton = {
                TextButton(onClick = {
                    showArchiveGroupConfirmDialog = false
                    viewModel.archiveGroup(group.id)
                    UiMessage.show(String.format(archivedMessageFormat, group.name))
                    onBack?.invoke()
                }) { Text(stringResource(com.finance.splitup.R.string.group_archive)) }
            },
            dismissButton = {
                TextButton(onClick = { showArchiveGroupConfirmDialog = false }) { Text(stringResource(com.finance.splitup.R.string.group_cancel)) }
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
        // Read at composition, not inside the export handler, so the texts
        // follow a language change.
        val pdfNotificationTitle = stringResource(com.finance.splitup.R.string.group_pdf_notification_title)
        val pdfNotificationBodyFormat = stringResource(com.finance.splitup.R.string.group_pdf_notification_body)
        val pdfShareSubjectFormat = stringResource(com.finance.splitup.R.string.group_pdf_share_subject)
        val pdfChooser = stringResource(com.finance.splitup.R.string.group_pdf_chooser)
        val pdfFailed = stringResource(com.finance.splitup.R.string.group_pdf_failed)
        val pdfErrorFormat = stringResource(com.finance.splitup.R.string.group_pdf_error)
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
                            pdfNotificationTitle,
                            String.format(pdfNotificationBodyFormat, group.name),
                            com.finance.splitup.viewmodel.FinanceViewModel.CHANNEL_EXPORTS_INSIGHTS
                        )
                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", pdfFile)
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "application/pdf"
                            putExtra(Intent.EXTRA_SUBJECT, String.format(pdfShareSubjectFormat, group.name))
                            putExtra(Intent.EXTRA_STREAM, uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(Intent.createChooser(intent, pdfChooser))
                    } else {
                        UiMessage.show(pdfFailed)
                    }
                } catch (e: Exception) {
                    UiMessage.show(String.format(pdfErrorFormat, e.localizedMessage))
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
