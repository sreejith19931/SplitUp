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
import com.finance.splitup.viewmodel.approveGroupRequest
import com.finance.splitup.viewmodel.rejectGroupRequest
import com.finance.splitup.viewmodel.recordSettlementPayment
import com.finance.splitup.viewmodel.refreshGroupApprovalRequests
import com.finance.splitup.viewmodel.withdrawApprovalRequests
import com.finance.splitup.viewmodel.sendSampleApprovalRequest
import java.util.Locale
import com.finance.splitup.data.UiMessage
import com.finance.splitup.ui.theme.SplitUpType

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
            UiMessage.show("Invitation sent to $name")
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
                                        onAddMember(name, email, false, false)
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
                                            onAddMember(name, email, false, false)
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
                                        Text("${contact.email} • Recent Friend", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Button(
                                        onClick = {
                                            viewModel.addRecentFriend(contact.name, contact.email)
                                            onAddMember(contact.name, contact.email, true, !contact.isSplitUpMember)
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
                                        Text("✨ Found on SplitUp: ${cloudSearchedContact!!.name}", style = SplitUpType.RowTitle)
                                        Text(cloudSearchedContact!!.email, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                                    }
                                    if (isCloudUserSelfOrExisting) {
                                        Text("Already in Group", style = SplitUpType.ChipLabel, color = MaterialTheme.colorScheme.onPrimaryContainer)
                                    } else {
                                        Button(
                                            onClick = {
                                                viewModel.addRecentFriend(cloudSearchedContact!!.name, cloudSearchedContact!!.email)
                                                addRegisteredOrInvite(cloudSearchedContact!!.name, cloudSearchedContact!!.email, true)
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
                                    val subText = if (contact.isSplitUpMember) "On SplitUp • Adds to the group" else "${contact.email} • Not on SplitUp (WhatsApp Invite)"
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
                                            addRegisteredOrInvite(contact.name, contact.email, contact.isSplitUpMember)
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
                                            onAddMember(searchQuery.trim(), customEmail, true, true)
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
                                                onAddMember(searchQuery.trim(), customEmail, true, true)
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
    onDismiss: () -> Unit,
    /** The token link from the view model. Null keeps the old link. */
    inviteUrl: String? = null
) {
    val context = LocalContext.current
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
