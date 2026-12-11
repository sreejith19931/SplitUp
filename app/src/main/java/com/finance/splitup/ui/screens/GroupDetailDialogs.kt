package com.finance.splitup.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.finance.splitup.R
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.finance.splitup.data.Group
import com.finance.splitup.data.GroupExpense
import com.finance.splitup.data.PaymentDeepLinkHelper
import com.finance.splitup.data.Settlement
import com.finance.splitup.data.UiMessage
import com.finance.splitup.ui.theme.SplitUpType
import com.finance.splitup.viewmodel.FinanceViewModel
import com.finance.splitup.viewmodel.approveGroupRequest
import com.finance.splitup.viewmodel.rejectGroupRequest
import com.finance.splitup.viewmodel.recordSettlementPayment
import com.finance.splitup.viewmodel.refreshGroupApprovalRequests
import com.finance.splitup.viewmodel.withdrawApprovalRequests
import com.finance.splitup.viewmodel.sendSampleApprovalRequest
import java.util.Locale

/**
 * Dialogs extracted from GroupDetailScreen to keep that file focused on the
 * group detail layout itself. Behavior is moved verbatim — only state that
 * lived in the screen (dialog visibility flags) is parameterized here.
 */

@Composable
fun EditGroupDetailsDialog(
    group: Group,
    viewModel: FinanceViewModel,
    onDismiss: () -> Unit
) {
    var editGroupName by remember { mutableStateOf(group.name) }
    var editGroupType by remember { mutableStateOf(group.type) }
    // Members are picked by tap. Typing "A, B, C" could not tell two members
    // with the same name apart, and a comma inside a name broke the list.
    var memberRows by remember(group) {
        mutableStateOf(com.finance.splitup.data.GroupMemberRows.of(group, viewModel.currentUserName, viewModel.currentUserEmail))
    }
    var editRequireApproval by remember { mutableStateOf(group.requireApproval) }
    val isCreator = viewModel.isGroupOwner(group)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(
                    imageVector = when (editGroupType) {
                        "Trip" -> Icons.Rounded.Flight
                        "Roommates" -> Icons.Rounded.Home
                        "Dinner" -> Icons.Rounded.Restaurant
                        else -> Icons.Rounded.Category
                    },
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text("Edit Group", fontWeight = FontWeight.SemiBold)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .imePadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = editGroupName,
                    onValueChange = { editGroupName = it },
                    label = { Text("Group Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )

                Text("Group Type", style = SplitUpType.ItemTitleMedium)
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("Trip", "Roommates", "Dinner", "Other").forEach { type ->
                        FilterChip(
                            selected = editGroupType == type,
                            onClick = { editGroupType = type },
                            label = { Text(type, style = SplitUpType.Caption) },
                            leadingIcon = {
                                Icon(
                                    imageVector = when (type) {
                                        "Trip" -> Icons.Rounded.Flight
                                        "Roommates" -> Icons.Rounded.Home
                                        "Dinner" -> Icons.Rounded.Restaurant
                                        else -> Icons.Rounded.Category
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp)
                                )
                            },
                            shape = RoundedCornerShape(10.dp)
                        )
                    }
                }

                Text(
                    text = stringResource(R.string.edit_group_members_title),
                    style = SplitUpType.ItemTitleMedium
                )
                val joinedRows = com.finance.splitup.data.GroupMemberRows.joined(memberRows)
                val invitedRows = com.finance.splitup.data.GroupMemberRows.invited(memberRows)
                joinedRows.forEach { row ->
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                        )
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = row.label +
                                        if (row.isCreator) " " + stringResource(R.string.edit_group_member_creator) else "",
                                    style = SplitUpType.RowTitle
                                )
                                if (row.email.isNotBlank()) {
                                    Text(
                                        text = row.email,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            IconButton(
                                onClick = {
                                    // Position in the CURRENT list: row.index is the
                                    // position when the dialog opened and stays put
                                    // after a removal.
                                    val at = memberRows.indexOfFirst { it.index == row.index }
                                    memberRows = com.finance.splitup.data.GroupMemberRows.removeAt(memberRows, at)
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.edit_group_member_remove, row.label),
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
                if (joinedRows.any { it.isNamesake }) {
                    Text(
                        text = stringResource(R.string.edit_group_member_namesake_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (invitedRows.isNotEmpty()) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        invitedRows.forEach { row ->
                            AssistChip(
                                onClick = {},
                                enabled = false,
                                label = {
                                    Text(
                                        row.label + " " + stringResource(R.string.edit_group_member_invited),
                                        style = SplitUpType.Caption
                                    )
                                },
                                shape = RoundedCornerShape(10.dp)
                            )
                        }
                    }
                }
                Text(
                    text = stringResource(R.string.edit_group_members_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Require Owner Approval", style = SplitUpType.BadgeLabel)
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                if (isCreator) "Require owner approval when non-owners edit/delete expenses or remove members" else "Only group creator (${group.createdBy.ifBlank { "Creator" }}) can change this setting",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = editRequireApproval,
                            onCheckedChange = { if (isCreator) editRequireApproval = it },
                            enabled = isCreator
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                if (editGroupName.isNotBlank()) {
                                        viewModel.updateGroup(
                        group.id,
                        editGroupName.trim(),
                        editGroupType,
                        com.finance.splitup.data.GroupMemberRows.joinedNames(memberRows),
                        requireApproval = editRequireApproval
                    )
                    onDismiss()
                }
            }) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun EditGroupExpenseDialog(
    group: Group,
    expense: GroupExpense,
    viewModel: FinanceViewModel,
    onDismiss: () -> Unit
) {
    var editTitle by remember { mutableStateOf(expense.title) }
    var editAmount by remember { mutableStateOf(formatInputNumber(expense.amount)) }
    // The payer is one person from a list of taps, never typed text.
    val payerRows = remember(group, expense.paidBy) {
        com.finance.splitup.data.GroupMemberRows.joined(
            com.finance.splitup.data.GroupMemberRows.of(group, viewModel.currentUserName, viewModel.currentUserEmail)
        )
    }
    var selectedPayer by remember(expense.paidBy, payerRows) {
        mutableStateOf(
            payerRows.firstOrNull { expense.paidBy.trim().equals("You", ignoreCase = true) && it.isSelf }?.index
                ?: payerRows.firstOrNull { it.name.trim() == expense.paidBy.trim() }?.index
                ?: payerRows.firstOrNull()?.index
        )
    }
    var payerMenuOpen by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit Shared Expense", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .imePadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = editTitle,
                    onValueChange = { editTitle = it },
                    label = { Text("Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )
                OutlinedTextField(
                    value = editAmount,
                    onValueChange = { editAmount = it },
                    label = { Text("Amount") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )
                ExposedDropdownMenuBox(
                    expanded = payerMenuOpen,
                    onExpandedChange = { payerMenuOpen = it }
                ) {
                    OutlinedTextField(
                        value = payerRows.firstOrNull { it.index == selectedPayer }?.label.orEmpty(),
                        onValueChange = {},
                        readOnly = true,
                        singleLine = true,
                        label = { Text(stringResource(R.string.edit_expense_paid_by)) },
                        placeholder = { Text(stringResource(R.string.edit_expense_paid_by_pick)) },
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
                                        if (row.isNamesake && row.email.isNotBlank())
                                            stringResource(R.string.edit_expense_payer_option, row.label, row.email)
                                        else row.label
                                    )
                                },
                                onClick = {
                                    selectedPayer = row.index
                                    payerMenuOpen = false
                                }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val amt = editAmount.parseAmount()
                val payerName = payerRows.firstOrNull { it.index == selectedPayer }?.name ?: expense.paidBy
                if (editTitle.isNotBlank() && amt > 0.0) {
                    val updated = expense.copy(
                        title = editTitle,
                        amount = amt,
                        paidBy = payerName.ifBlank { "You" }
                    )
                    viewModel.updateGroupExpense(group.id, updated)
                    onDismiss()
                }
            }) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun DeleteGroupConfirmDialog(
    group: Group,
    viewModel: FinanceViewModel,
    onDeleted: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.size(52.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteForever,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
        },
        title = {
            Text("Delete Group '${group.name}'?", fontWeight = FontWeight.Bold)
        },
        text = {
            Text("Are you sure you want to delete '${group.name}'? All shared expenses and member balances will be removed. This cannot be undone.")
        },
        confirmButton = {
            Button(
                onClick = {
                    onDismiss()
                    viewModel.deleteGroup(group.id)
                    onDeleted()
                },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError)
            ) {
                Text("Delete group")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

/** Viewer-local display name: the signed-in user renders as "You"; everyone
 *  else keeps their stored display name. Underlying data is unchanged. */
/**
 * Shows "You" only for the viewer's own entry.
 *
 * The comparison is exact (trimmed). The old check was case-insensitive, so
 * with two accounts whose display names differ only by letter case the OTHER
 * person's name was labelled "You" as well — the header said "→ You" while
 * the section below named the other person.
 */
private fun memberDisplayForViewer(member: String, viewModel: com.finance.splitup.viewmodel.FinanceViewModel): String {
    val m = member.trim()
    if (m.equals("You", ignoreCase = true)) return "You"
    return if (m == viewModel.currentUserName.trim()) "You" else member
}

private fun payerDisplayName(payer: String, viewModel: com.finance.splitup.viewmodel.FinanceViewModel): String =
    memberDisplayForViewer(payer, viewModel)

private fun payeeDisplayName(payee: String, viewModel: com.finance.splitup.viewmodel.FinanceViewModel): String =
    memberDisplayForViewer(payee, viewModel)

@Composable
fun SettlementPaymentDialog(
    group: Group,
    viewModel: FinanceViewModel,
    settlement: Settlement,
    currencySymbol: String,
    onResult: (isPendingApproval: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val userProfile by viewModel.userProfile.collectAsState()
    var customPayer by remember(settlement) { mutableStateOf(settlement.from) }
    var customPayee by remember(settlement) { mutableStateOf(settlement.to) }
    var cashAmountInput by remember(settlement) { mutableStateOf(formatInputNumber(settlement.amount)) }
    // Opening a payment portal must NEVER record the payment by itself. The
    // pending confirmation lives in the VIEWMODEL (not this dialog's state) —
    // launching PayPal can briefly destroy the activity, and a dialog-local
    // flag would be lost along with the confirmation.
    var paypalHandleInput by remember(settlement) { mutableStateOf("") }

    // The recorded payment must always connect two different people.
    fun samePerson(a: String, b: String): Boolean = a.trim() == b.trim()

    // The payment options are taller than one screen at 2.0x font scale, so
    // this dialog scrolls its body and keeps the Close row pinned. Before, the
    // last option sat behind the Close row and could not be reached.
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .heightIn(max = 800.dp),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .imePadding()
                        .padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(52.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Payment,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                        }
                    }
                    Text(
                        text = "Payment: ${payerDisplayName(customPayer, viewModel)} → ${payeeDisplayName(customPayee, viewModel)}",
                        style = SplitUpType.SectionTitle,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Center
                    )
                // Payer Selection
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Payer (Who pays):", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        group.allMembers.forEach { member ->
                            FilterChip(
                                selected = customPayer == member,
                                onClick = {
                                    // Never silently flip the direction: a swap turned
                                    // "A pays B" into "B pays A" with one tap. A
                                    // clashing tap is ignored; the user picks the other
                                    // side first.
                                    if (!samePerson(member, customPayee)) customPayer = member
                                },
                                // Underlying value stays the stored member name —
                                // only the label shows the viewer as "You".
                                label = { Text(memberDisplayForViewer(member, viewModel), style = SplitUpType.Caption) }
                            )
                        }
                    }
                }

                // Payee Selection
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Payee (Who gets paid):", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        group.allMembers.forEach { member ->
                            FilterChip(
                                selected = customPayee == member,
                                onClick = {
                                    if (!samePerson(member, customPayer)) customPayee = member
                                },
                                label = { Text(memberDisplayForViewer(member, viewModel), style = SplitUpType.Caption) }
                            )
                        }
                    }
                }

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("Payment Amount", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        OutlinedTextField(
                            value = cashAmountInput,
                            onValueChange = { cashAmountInput = it },
                            label = { Text("Amount ($currencySymbol)") },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                        )
                    }
                }

                val groupCurr = group.expenses.firstOrNull()?.currency ?: viewModel.defaultCurrency
                val upiCurr = if (groupCurr.contains("INR") || groupCurr.contains("₹")) "INR" else "EUR"

                fun handleExecuteSettlement(paidAmt: Double, curr: String) {
                    if (samePerson(customPayer, customPayee)) {
                        UiMessage.show("Choose two different people: payer and payee must differ.")
                        return
                    }
                    if (paidAmt <= 0.0) return
                    viewModel.recordSettlementPayment(
                        group = group,
                        payer = customPayer,
                        payee = customPayee,
                        amount = paidAmt,
                        currency = curr,
                        onResult = { isPending ->
                            if (isPending) {
                                UiMessage.showLong("Settlement payment request sent to $customPayee for approval! ✉️")
                            } else {
                                UiMessage.show("Payment of $currencySymbol${String.format(Locale.US, "%.2f", paidAmt)} from $customPayer to $customPayee recorded!")
                            }
                            onResult(isPending)
                            onDismiss()
                        }
                    )
                }

                // Option 1: Confirm Cash Payment / Custom Payment
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            val paidAmt = cashAmountInput.parseAmount()
                            handleExecuteSettlement(paidAmt, groupCurr)
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                    ) {
                        Icon(Icons.Rounded.Payment, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Confirm Payment", fontWeight = FontWeight.Bold)
                    }
                }

                HorizontalDivider()

                // Option 2: Payment via App (PayPal, Venmo, Revolut, UPI)
                // Target the payee member (customPayee / settlement.to), NOT the logged-in debtor's own userProfile
                val registeredUsersList by viewModel.registeredUsers.collectAsState()
                // Exact name first: with two accounts that share a display name
                // the case-insensitive lookup returned the OTHER account's
                // contact, so the dialog prefilled and labelled the wrong
                // PayPal handle.
                val payeeContact = registeredUsersList.find { it.name.trim() == customPayee.trim() }
                    ?: registeredUsersList.find { it.name.trim().equals(customPayee.trim(), ignoreCase = true) }
                val isSelfPayee = customPayee.trim() == viewModel.currentUserName.trim() || customPayee.trim().equals("You", ignoreCase = true)

                val paypalHandle = if (isSelfPayee) userProfile.paypalHandle.trim().removePrefix("@") else payeeContact?.paypalHandle?.trim()?.removePrefix("@") ?: ""
                val venmoHandle = if (isSelfPayee) userProfile.venmoHandle.trim().removePrefix("@") else payeeContact?.venmoHandle?.trim()?.removePrefix("@") ?: ""
                val revolutHandle = if (isSelfPayee) userProfile.revolutHandle.trim().removePrefix("@") else payeeContact?.revolutHandle?.trim()?.removePrefix("@") ?: ""
                val upiVpa = if (isSelfPayee) userProfile.upiVpa.trim() else payeeContact?.upiVpa?.trim() ?: ""

                // Prefill the PayPal username from the payee's saved handle —
                // the only editable part of the PayPal flow, since PayPal deep
                // links accept the amount/recipient solely via the username.
                androidx.compose.runtime.LaunchedEffect(customPayee) {
                    // Follow the selected payee: a handle typed for the previous
                    // payee must not be reused for a different person.
                    paypalHandleInput = paypalHandle
                }

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Direct App Payment to ${payeeDisplayName(customPayee, viewModel)}", style = SplitUpType.RowTitleMedium)
                    Text(
                        "Paying in another app does not count as paid. Come back and tap Confirm.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    OutlinedTextField(
                        value = paypalHandleInput,
                        onValueChange = { paypalHandleInput = it },
                        label = { Text("PayPal username (${payeeDisplayName(customPayee, viewModel)})") },
                        placeholder = { Text("e.g. @john — the only field you can correct") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    )

                    OutlinedButton(
                        onClick = {
                            val paidAmt = cashAmountInput.parseAmount()
                            if (paidAmt <= 0.0) {
                                UiMessage.show("Enter the payment amount first.")
                                return@OutlinedButton
                            }
                            val cleanHandle = paypalHandleInput.trim()
                                .removePrefix("https://paypal.me/")
                                .removePrefix("paypal.me/")
                                .removePrefix("@")
                                .trim()
                            if (cleanHandle.isBlank()) {
                                UiMessage.showLong("Enter $customPayee's PayPal username to open their payment page.")
                                return@OutlinedButton
                            }
                            val launched = PaymentDeepLinkHelper.launchPaypalPayment(
                                context = context,
                                paypalHandle = cleanHandle,
                                amount = paidAmt,
                                payeeName = customPayee,
                                currencySymbol = groupCurr
                            )
                            if (launched) {
                                viewModel.markPendingPortalPayment(
                                    com.finance.splitup.viewmodel.FinanceViewModel.PendingPortalPayment(
                                        portal = "PayPal",
                                        groupId = group.id,
                                        groupName = group.name,
                                        payer = customPayer,
                                        payee = customPayee,
                                        amount = paidAmt,
                                        currency = groupCurr
                                    )
                                )
                                // Close this dialog — the standalone
                                // post-return confirmation takes over.
                                onDismiss()
                            }
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary)
                    ) {
                        Icon(Icons.Rounded.Payment, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Pay with PayPal", style = SplitUpType.ItemTitle)
                    }

                    OutlinedButton(
                        onClick = {
                            val paidAmt = cashAmountInput.parseAmount()
                            val launched = PaymentDeepLinkHelper.launchVenmoPayment(
                                context = context,
                                venmoHandle = venmoHandle,
                                amount = paidAmt,
                                payeeName = customPayee,
                                note = "SplitUp Settlement"
                            )
                            if (launched) {
                                viewModel.markPendingPortalPayment(
                                    com.finance.splitup.viewmodel.FinanceViewModel.PendingPortalPayment(
                                        portal = "Venmo",
                                        groupId = group.id,
                                        groupName = group.name,
                                        payer = customPayer,
                                        payee = customPayee,
                                        amount = cashAmountInput.parseAmount(),
                                        currency = groupCurr
                                    )
                                )
                                // Close this dialog — the standalone
                                // post-return confirmation takes over.
                                onDismiss()
                            }
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary)
                    ) {
                        Icon(Icons.Rounded.Payment, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Pay with Venmo", style = SplitUpType.ItemTitle)
                    }

                    OutlinedButton(
                        onClick = {
                            val launched = PaymentDeepLinkHelper.launchRevolutPayment(
                                context = context,
                                revolutTag = revolutHandle,
                                payeeName = customPayee
                            )
                            if (launched) {
                                viewModel.markPendingPortalPayment(
                                    com.finance.splitup.viewmodel.FinanceViewModel.PendingPortalPayment(
                                        portal = "Revolut",
                                        groupId = group.id,
                                        groupName = group.name,
                                        payer = customPayer,
                                        payee = customPayee,
                                        amount = 0.0,
                                        currency = groupCurr
                                    )
                                )
                                // Close this dialog — the standalone
                                // post-return confirmation takes over.
                                onDismiss()
                            }
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary)
                    ) {
                        Icon(Icons.Rounded.Payment, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Pay with Revolut", style = SplitUpType.ItemTitle)
                    }

                    OutlinedButton(
                        onClick = {
                            val paidAmt = cashAmountInput.parseAmount()
                            val launched = PaymentDeepLinkHelper.launchUpiPayment(
                                context = context,
                                vpa = upiVpa,
                                payeeName = customPayee,
                                amount = paidAmt,
                                currency = upiCurr
                            )
                            if (launched) {
                                viewModel.markPendingPortalPayment(
                                    com.finance.splitup.viewmodel.FinanceViewModel.PendingPortalPayment(
                                        portal = "UPI / Banking App",
                                        groupId = group.id,
                                        groupName = group.name,
                                        payer = customPayer,
                                        payee = customPayee,
                                        amount = paidAmt,
                                        currency = groupCurr
                                    )
                                )
                                // Close this dialog — the standalone
                                // post-return confirmation takes over.
                                onDismiss()
                            }
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary)
                    ) {
                        Icon(Icons.Rounded.Smartphone, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Pay via UPI / Banking App", style = SplitUpType.ItemTitle)
                    }
                }

                // The confirmation is the standalone post-return dialog
                // (driven by viewModel.pendingPortalPayment in
                // GroupDetailScreen) — deliberately NOT duplicated here.
                }

                HorizontalDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("Close")
                    }
                }
            }
        }
    }
}

@Composable
fun SettlementCelebrationDialog(
    isSettlementPendingApproval: Boolean,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                var emojiShown by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) { emojiShown = true }
                val emojiScale by androidx.compose.animation.core.animateFloatAsState(
                    targetValue = if (emojiShown) 1f else 0.3f,
                    animationSpec = androidx.compose.animation.core.spring(
                        dampingRatio = androidx.compose.animation.core.Spring.DampingRatioMediumBouncy,
                        stiffness = androidx.compose.animation.core.Spring.StiffnessMedium
                    ),
                    label = "celebrationEmojiScale"
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(72.dp),
                    contentAlignment = Alignment.Center
                ) {
                    ConfettiBurst(modifier = Modifier.fillMaxSize())
                    Text(
                        if (isSettlementPendingApproval) "✉️" else "🎉",
                        fontSize = 48.sp,
                        modifier = Modifier.graphicsLayer {
                            scaleX = emojiScale
                            scaleY = emojiScale
                        }
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(if (isSettlementPendingApproval) "Settlement Request Sent!" else "Settlement Recorded!", style = SplitUpType.ScreenSubtitleStrong)
            }
        },
        text = {
            Text(
                if (isSettlementPendingApproval)
                    "Payment request sent to receiver for approval. Group balances will update automatically once confirmed!"
                else
                    "Debt successfully settled and recorded to group expenses. Outstanding balances have been updated.",
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(onClick = onDismiss, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                Text(if (isSettlementPendingApproval) "Got It!" else "Awesome!", fontWeight = FontWeight.Bold)
            }
        },
        shape = RoundedCornerShape(24.dp)
    )
}

@Composable
fun RemoveMemberConfirmDialog(
    group: Group,
    member: Pair<String, String>,
    viewModel: FinanceViewModel,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Remove ${member.first}?", fontWeight = FontWeight.Bold) },
        text = { Text("Are you sure you want to remove '${member.first}' from ${group.name}? You can add them back later.") },
        confirmButton = {
            TextButton(
                onClick = {
                    viewModel.removeGroupMember(group.id, member.first, member.second)
                    onDismiss()
                }
            ) {
                Text("Remove", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
