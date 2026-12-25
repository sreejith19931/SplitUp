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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.finance.splitup.R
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
import com.finance.splitup.viewmodel.refreshGroupApprovalRequests
import com.finance.splitup.viewmodel.withdrawApprovalRequests
import com.finance.splitup.viewmodel.sendSampleApprovalRequest
import java.util.Locale
import com.finance.splitup.data.UiMessage
import com.finance.splitup.ui.components.DisclosureType
import com.finance.splitup.ui.components.ProminentDisclosureDialog
import com.finance.splitup.ui.theme.SplitUpType

/** A typed custom name without an email is stored as an empty address, never
 *  a fabricated `@splitup.app` address that looks like a real account. */
internal fun customMemberEmail(input: String): String {
    val trimmed = input.trim()
    return if (trimmed.contains('@')) trimmed else ""
}

@Composable
@OptIn(ExperimentalPermissionsApi::class)
fun MemberSearchAndAddDialog(
    group: Group,
    viewModel: FinanceViewModel,
    onDismiss: () -> Unit,
    onAddMember: (String, String, Boolean, Boolean) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    val context = LocalContext.current
    val contactPermissionState = rememberPermissionState(permission = android.Manifest.permission.READ_CONTACTS)
    val recentFriends by viewModel.recentFriends.collectAsState()
    var cloudSearchedContact by remember { mutableStateOf<com.finance.splitup.data.AppContact?>(null) }
    var isSearchingCloud by remember { mutableStateOf(false) }
    var showContactsDisclosure by remember { mutableStateOf(false) }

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
    // R54: resolve contacts through exact lookup documents only.
    LaunchedEffect(contactPermissionState.status.isGranted) {
        if (contactPermissionState.status.isGranted) {
            val emails = SampleContacts.loadDeviceContacts(context).map { it.email }
            viewModel.lookupUsersByEmails(emails)
        }
    }
    LaunchedEffect(searchQuery) {
        if (searchQuery.contains('@')) viewModel.lookupUsersByEmails(listOf(searchQuery))
    }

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

    // A contact that has an email is identified by that email, never by
    // display name: two accounts can share a name, and a name match used to
    // report "Already in Group" and block the invite.
    fun isAlreadyInGroup(name: String, email: String): Boolean {
        val e = email.trim().lowercase()
        if (e.isNotBlank()) {
            return e == selfEmail || group.memberEmails.any { it.trim().lowercase() == e }
        }
        return existingMembers.contains(name.trim().lowercase())
    }

    // A contact that SplitUp already knows must never be offered the WhatsApp
    // invite dialog: that dialog was shown for registered accounts too, with
    // the text "is a custom member or not registered on SplitUp". Registered
    // contacts take the in-app add path (isPending = false); custom names and
    // unknown emails keep the invite-link path.
    val invitationSentFormat = stringResource(R.string.group_section_invitation_sent)
    fun addRegisteredOrInvite(name: String, email: String, isRegistered: Boolean) {
        // QA defect #16: a registered user must get a real invitation, not the
        // "not registered" WhatsApp dialog. The invitation is always pending: the
        // other account accepts it, so nobody is pulled into a shared group
        // without consent.
        //
        // The 4th flag tells the caller whether the WhatsApp link is needed. It
        // is not the same question as "pending": a registered account is also
        // pending, but it accepts inside the app and needs no link.
        onAddMember(name, email, true, !isRegistered)
        if (isRegistered) {
            UiMessage.show(String.format(invitationSentFormat, name))
        }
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

    if (showContactsDisclosure) {
        ProminentDisclosureDialog(
            type = DisclosureType.ContactsAccess,
            onConfirm = {
                showContactsDisclosure = false
                try {
                    contactPermissionState.launchPermissionRequest()
                } catch (_: Exception) {
                    try {
                        val intent = android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                            data = android.net.Uri.fromParts("package", context.packageName, null)
                        }
                        context.startActivity(intent)
                    } catch (_: Exception) {}
                }
            },
            onDismiss = { showContactsDisclosure = false }
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(stringResource(R.string.group_section_add_member), fontWeight = FontWeight.Bold) },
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
                    label = { Text(stringResource(R.string.group_section_search_hint)) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    trailingIcon = if (searchQuery.isNotEmpty()) {
                        {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Rounded.Clear, contentDescription = stringResource(R.string.group_section_clear))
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
                                        onAddMember(name, customMemberEmail(name), true, true)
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
                                        Text(stringResource(R.string.group_section_add_custom, searchQuery.trim()), style = SplitUpType.RowTitle, color = MaterialTheme.colorScheme.onPrimaryContainer)
                                        Text(stringResource(R.string.group_section_add_custom_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f))
                                    }
                                    Button(
                                        onClick = {
                                            val name = searchQuery.trim()
                                            onAddMember(name, customMemberEmail(name), true, true)
                                        },
                                        modifier = Modifier.height(36.dp),
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Text(stringResource(R.string.group_section_add), style = SplitUpType.Caption)
                                    }
                                }
                            }
                        }
                    }
                    if (searchQuery.isBlank() && recentFiltered.isNotEmpty()) {
                        item {
                            Text(stringResource(R.string.group_section_recent_friends), style = SplitUpType.ItemTitle, color = MaterialTheme.colorScheme.primary)
                        }
                        items(recentFiltered, key = { "recent_${it.email}" }) { contact ->
                            Surface(
                                modifier = Modifier
                                    .animateItem()
                                    .fillMaxWidth()
                                    .clickable {
                                        viewModel.addRecentFriend(contact.name, contact.email)
                                        onAddMember(contact.name, contact.email, true, !contact.isSplitUpMember)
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
                                        Text(stringResource(R.string.group_section_recent_friend_row, contact.email), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Button(
                                        onClick = {
                                            viewModel.addRecentFriend(contact.name, contact.email)
                                            onAddMember(contact.name, contact.email, true, !contact.isSplitUpMember)
                                        },
                                        modifier = Modifier.height(36.dp),
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Text(stringResource(R.string.group_section_invite), style = SplitUpType.Caption)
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
                                            Text(stringResource(R.string.group_section_contacts_optional), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                        }
                                        Text(
                                            stringResource(R.string.group_section_contacts_hint),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        TextButton(
                                            onClick = { showContactsDisclosure = true }
                                        ) {
                                            Text(stringResource(R.string.group_section_contacts_grant))
                                        }
                                    }
                                }
                            }
                        }
                        item {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(stringResource(R.string.group_section_device_contacts), style = SplitUpType.ItemTitle, color = MaterialTheme.colorScheme.primary)
                        }
                    }

                    if (cloudSearchedContact != null) {
                        val isCloudUserSelfOrExisting = isAlreadyInGroup(cloudSearchedContact!!.name, cloudSearchedContact!!.email)
                        item {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (!isCloudUserSelfOrExisting) {
                                            viewModel.addRecentFriend(cloudSearchedContact!!.name, cloudSearchedContact!!.email)
                                            addRegisteredOrInvite(cloudSearchedContact!!.name, cloudSearchedContact!!.email, true)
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
                                        Text(stringResource(R.string.group_section_found_on_splitup, cloudSearchedContact!!.name), style = SplitUpType.RowTitle)
                                        Text(cloudSearchedContact!!.email, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                                    }
                                    if (isCloudUserSelfOrExisting) {
                                        Text(stringResource(R.string.group_section_already_in_group), style = SplitUpType.ChipLabel, color = MaterialTheme.colorScheme.onPrimaryContainer)
                                    } else {
                                        Button(
                                            onClick = {
                                                viewModel.addRecentFriend(cloudSearchedContact!!.name, cloudSearchedContact!!.email)
                                                addRegisteredOrInvite(cloudSearchedContact!!.name, cloudSearchedContact!!.email, true)
                                            },
                                            modifier = Modifier.height(36.dp),
                                            shape = RoundedCornerShape(8.dp)
                                        ) {
                                            Text(stringResource(R.string.group_section_invite), style = SplitUpType.Caption)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    items(filteredContacts, key = { it.email }) { contact ->
                        val isAlreadyMember = isAlreadyInGroup(contact.name, contact.email)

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
                                        addRegisteredOrInvite(contact.name, contact.email, contact.isSplitUpMember)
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
                                                    stringResource(R.string.group_section_already_in_group),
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
                                                    stringResource(R.string.group_section_on_splitup),
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onPrimary,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        }
                                    }
                                    val subText = if (contact.isSplitUpMember) stringResource(R.string.group_section_sub_on_splitup)
                                    else stringResource(R.string.group_section_sub_not_on_splitup, contact.email)
                                    Text(subText, style = MaterialTheme.typography.bodySmall, color = if (contact.isSplitUpMember && !isAlreadyMember) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if (isAlreadyMember) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = com.finance.splitup.ui.theme.EmeraldSuccess.copy(alpha = 0.2f)
                                    ) {
                                        Text(
                                            stringResource(R.string.group_section_member),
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
                                            addRegisteredOrInvite(contact.name, contact.email, contact.isSplitUpMember)
                                        },
                                        modifier = Modifier.height(36.dp),
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Text(stringResource(R.string.group_section_invite), style = SplitUpType.Caption)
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
                                            onAddMember(searchQuery.trim(), customMemberEmail(searchQuery), true, true)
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
                                        Text(stringResource(R.string.group_section_add_custom, searchQuery.trim()), style = SplitUpType.RowTitle, color = MaterialTheme.colorScheme.onPrimaryContainer)
                                        Text(if (isCustomSelfOrExisting) stringResource(R.string.group_section_cannot_add) else stringResource(R.string.group_section_custom_member), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f))
                                    }
                                    if (!isCustomSelfOrExisting) {
                                        Button(
                                            onClick = {
                                                onAddMember(searchQuery.trim(), customMemberEmail(searchQuery), true, true)
                                            },
                                            modifier = Modifier.height(36.dp),
                                            shape = RoundedCornerShape(8.dp)
                                        ) {
                                            Text(stringResource(R.string.group_section_add_and_invite), style = SplitUpType.Caption)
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
                Text(stringResource(R.string.group_dialog_cancel))
            }
        }
    )
}

@Composable
fun GroupQrCodeDialog(
    group: Group,
    onDismiss: () -> Unit,
    /** The token link from the view model. Null keeps the old link. */
    inviteUrl: String? = null
) {
    val context = LocalContext.current
    val clipLabel = stringResource(R.string.group_section_clip_label)
    val linkCopiedText = stringResource(R.string.group_section_link_copied)
    val inviteUrl = inviteUrl ?: "https://splitupfin.vercel.app/invite?groupId=${group.id}"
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
                Text(stringResource(R.string.group_section_qr_title), fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = stringResource(R.string.group_section_qr_scan, group.name),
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
                            contentDescription = stringResource(R.string.group_section_qr_content_desc),
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(stringResource(R.string.group_section_qr_failed), style = MaterialTheme.typography.bodySmall)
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
                            val clip = android.content.ClipData.newPlainText(clipLabel, inviteUrl)
                            clipboard.setPrimaryClip(clip)
                            UiMessage.show(linkCopiedText)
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
                            text = stringResource(R.string.group_section_tap_to_copy),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text(stringResource(R.string.group_dialog_close))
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
                Text(stringResource(R.string.group_section_pdf_title), style = SplitUpType.SectionTitle)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.group_section_pdf_summary, group.name), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(stringResource(R.string.group_section_pdf_active_members), fontWeight = FontWeight.Medium)
                            Text(pluralStringResource(R.plurals.group_section_pdf_members, group.allMembers.size, group.allMembers.size), fontWeight = FontWeight.Bold)
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(stringResource(R.string.group_section_pdf_pending), fontWeight = FontWeight.Medium)
                            Text(pluralStringResource(R.plurals.group_section_pdf_transfers, settlements.size, settlements.size), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
                Text(stringResource(R.string.group_section_pdf_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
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
                Text(stringResource(R.string.group_section_pdf_generate))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.group_dialog_cancel))
            }
        }
    )
}

internal fun formatNameToFirstAndLastInitial(name: String, currentUserName: String = ""): String {
    if (name.isBlank()) return name
    // Exact text only. Two accounts can carry the same name differing in one
    // letter's case, and a case-folded match labelled the other person's expense
    // "Paid by You" (two-phone QA, 11 Dec).
    if (name.equals("You", ignoreCase = true) || (currentUserName.isNotBlank() && name.trim() == currentUserName.trim())) {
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
            // Read the text before the try: a composable call cannot sit in one.
            val paymentFormat = stringResource(R.string.group_section_approval_payment)
            val paymentShort = stringResource(R.string.group_section_approval_payment_short, req.requestedBy)
            val reqText = if (req.requestType == "SETTLEMENT_RECORD") {
                try {
                    val exp = kotlinx.serialization.json.Json.decodeFromString(com.finance.splitup.data.GroupExpense.serializer(), req.payloadJson)
                    val sym = Currencies.getSymbol(exp.currency)
                    val amtStr = com.finance.splitup.data.LocaleFormats.fixed2(exp.amount)
                    String.format(paymentFormat, req.requestedBy, "$sym$amtStr")
                } catch (_: Exception) {
                    paymentShort
                }
            } else {
                stringResource(
                    R.string.group_section_approval_requested,
                    req.requestedBy,
                    req.requestType.lowercase().replace("_", " ")
                )
            }
            val reqBadge = if (req.requestType == "SETTLEMENT_RECORD") stringResource(R.string.group_section_badge_settlement)
            else req.requestType.replace("_", " ")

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
                    Text(
                        stringResource(
                            if (req.requestType == "SETTLEMENT_RECORD") R.string.group_section_confirm_receipt
                            else R.string.group_section_approve
                        ),
                        style = SplitUpType.ChipLabel
                    )
                }
                OutlinedButton(
                    onClick = { viewModel.rejectGroupRequest(req) },
                    modifier = Modifier.weight(1f).height(36.dp),
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = CrimsonDanger)
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.group_section_decline), style = SplitUpType.ChipLabel)
                }
            }
        }
    }
}
