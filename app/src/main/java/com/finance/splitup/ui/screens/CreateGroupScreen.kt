package com.finance.splitup.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.content.Intent
import com.finance.splitup.data.AppContact
import com.finance.splitup.data.SampleContacts
import com.finance.splitup.data.UiMessage
import com.finance.splitup.viewmodel.FinanceViewModel
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.isGranted
import com.google.accompanist.permissions.rememberPermissionState
import androidx.compose.ui.res.stringResource
import com.finance.splitup.R
import com.finance.splitup.ui.components.DisclosureType
import com.finance.splitup.ui.components.ProminentDisclosureDialog
import com.finance.splitup.ui.theme.SplitUpType

private data class SelectedInvite(val name: String, val email: String, val registered: Boolean)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, ExperimentalPermissionsApi::class)
@Composable
fun CreateGroupScreen(
    viewModel: FinanceViewModel,
    onBack: () -> Unit,
    onGroupCreated: (String) -> Unit
) {
    var groupName by remember { mutableStateOf("") }
    var groupType by remember { mutableStateOf("Trip") }
    val emojis = listOf("✈️", "🏠", "🍕", "💼", "🎮", "🎁", "🌴", "☕", "🚗", "🏖️")
    var selectedEmoji by remember { mutableStateOf("✈️") }
    var selectedColorHex by remember { mutableStateOf("#3B82F6") }
    var memberSearchQuery by remember { mutableStateOf("") }
    // Invitees are keyed by email. Two contacts can share a display name, and
    // a name-keyed chip removed both and kept the wrong email.
    var selectedInvitees by remember { mutableStateOf(emptyList<SelectedInvite>()) }
    val selectedMembers = remember(selectedInvitees) { selectedInvitees.map { it.name } }
    val selectedMemberEmails = remember(selectedInvitees) {
        selectedInvitees.map { it.email }.filter { it.contains("@") }
    }
    val inviteNames = remember(selectedInvitees) {
        selectedInvitees.filter { !it.registered }.map { it.name }
    }
    var showContactsDisclosure by remember { mutableStateOf(false) }
    var requireApproval by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var createdGroupId by remember { mutableStateOf<String?>(null) }
    // The invite link carries a single-use token, so it is created after the
    // group exists and the owner is signed in.
    var createdInviteUrl by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(createdGroupId) {
        val id = createdGroupId ?: return@LaunchedEffect
        viewModel.createInviteLink(id) { link, _ -> createdInviteUrl = link }
    }

    val context = LocalContext.current
    val contactPermissionState = rememberPermissionState(permission = android.Manifest.permission.READ_CONTACTS)
    val registeredCloudUsers by viewModel.registeredUsers.collectAsState()
    val registeredUserEmails by viewModel.registeredUserEmails.collectAsState()
    // R54: bounded lookup by email for contacts and typed addresses.
    LaunchedEffect(contactPermissionState.status.isGranted) {
        if (contactPermissionState.status.isGranted) {
            val emails = SampleContacts.loadDeviceContacts(context).map { it.email }
            viewModel.lookupUsersByEmails(emails)
        }
    }
    LaunchedEffect(memberSearchQuery) {
        if (memberSearchQuery.contains('@')) viewModel.lookupUsersByEmails(listOf(memberSearchQuery))
    }

    val allContacts = remember(contactPermissionState.status.isGranted, registeredCloudUsers, registeredUserEmails, memberSearchQuery) {
        val deviceList = if (contactPermissionState.status.isGranted) {
            SampleContacts.loadDeviceContacts(context)
        } else {
            emptyList()
        }
        val deviceEmails = deviceList.map { it.email.lowercase() }.toSet()
        val registeredSet = registeredUserEmails + registeredCloudUsers.map { it.email.lowercase() }
        val visibleCloudUsers = if (memberSearchQuery.isNotBlank()) {
            registeredCloudUsers.filter {
                it.name.contains(memberSearchQuery, ignoreCase = true) ||
                        it.email.contains(memberSearchQuery, ignoreCase = true)
            }
        } else {
            registeredCloudUsers.filter { it.email.lowercase() in deviceEmails }
        }
        val deviceListFiltered = if (memberSearchQuery.isNotBlank()) {
            deviceList.filter {
                it.name.contains(memberSearchQuery, ignoreCase = true) ||
                        it.email.contains(memberSearchQuery, ignoreCase = true)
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

    val types = listOf("Trip", "Roommates", "Dinner", "Other")
    // The stored type stays one of these four words in every language; only
    // the chip label is translated.
    fun typeLabelRes(type: String): Int = when (type) {
        "Roommates" -> R.string.create_group_type_roommates
        "Dinner" -> R.string.create_group_type_dinner
        "Other" -> R.string.create_group_type_other
        else -> R.string.create_group_type_trip
    }

    val errorNoName = stringResource(R.string.create_group_error_no_name)

    val selfName = viewModel.currentUserName.lowercase()
    val selfEmail = viewModel.currentUserEmail.lowercase()
    val creatorNames = remember(selfName, selfEmail) { listOf("you", selfName, selfEmail) }

    val filteredContacts = remember(memberSearchQuery, selectedMembers, selectedMemberEmails, allContacts, selfName, selfEmail) {
        val existing = (selectedMembers.map { it.lowercase() } + creatorNames).distinct()
        val existingEmails = (selectedMemberEmails.map { it.lowercase() } + listOf(selfEmail)).distinct()

        val matches = if (memberSearchQuery.isBlank()) {
            allContacts
        } else {
            allContacts.filter { contact ->
                contact.name.contains(memberSearchQuery, ignoreCase = true) ||
                        contact.email.contains(memberSearchQuery, ignoreCase = true)
            }
        }

        matches.sortedWith(
            compareByDescending<AppContact> { contact ->
                existing.contains(contact.name.lowercase()) || existingEmails.contains(contact.email.lowercase())
            }.thenByDescending { contact ->
                contact.isSplitUpMember
            }.thenBy { contact ->
                contact.name.lowercase()
            }
        )
    }

    val isExactMatch = filteredContacts.any { it.name.equals(memberSearchQuery.trim(), ignoreCase = true) || it.email.equals(memberSearchQuery.trim(), ignoreCase = true) }
    val isCustomSelfOrExisting = memberSearchQuery.isNotBlank() && (
        selectedMembers.map { it.lowercase() }.contains(memberSearchQuery.trim().lowercase()) ||
        creatorNames.contains(memberSearchQuery.trim().lowercase()) ||
        (memberSearchQuery.contains("@") && memberSearchQuery.trim().lowercase() == selfEmail)
    )

    fun addMember(name: String, email: String, registered: Boolean) {
        val trimmed = name.trim()
        if (trimmed.isBlank()) return
        val cleanEmail = email.trim().lowercase()
        if (cleanEmail.isNotBlank()) {
            if (cleanEmail == selfEmail || selectedInvitees.any { it.email.equals(cleanEmail, ignoreCase = true) }) return
        } else {
            if (creatorNames.contains(trimmed.lowercase()) || selectedInvitees.any { it.email.isBlank() && it.name == trimmed }) return
        }
        selectedInvitees = selectedInvitees + SelectedInvite(trimmed, cleanEmail, registered)
    }

    fun removeInvite(invite: SelectedInvite) {
        selectedInvitees = selectedInvitees.filterNot { it == invite }
    }

    fun removeContact(contact: AppContact) {
        selectedInvitees = if (contact.email.contains("@")) {
            selectedInvitees.filterNot { it.email.equals(contact.email, ignoreCase = true) }
        } else {
            selectedInvitees.filterNot { it.email.isBlank() && it.name == contact.name }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.create_group_title), style = SplitUpType.ScreenSubtitle) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.group_back)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedTextField(
                value = groupName,
                onValueChange = {
                    groupName = it
                    errorMessage = null
                },
                label = { Text(stringResource(R.string.create_group_name_label)) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                singleLine = true,
                isError = errorMessage != null && groupName.isBlank()
            )

            Text(stringResource(R.string.create_group_type_section), style = SplitUpType.SectionTitle)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                types.forEach { type ->
                    FilterChip(
                        selected = groupType == type,
                        onClick = { groupType = type },
                        label = { Text(stringResource(typeLabelRes(type))) },
                        shape = RoundedCornerShape(12.dp)
                    )
                }
            }

            Text(stringResource(R.string.create_group_icon_section), style = SplitUpType.SectionTitle)
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(emojis) { emoji ->
                    Surface(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .clickable { selectedEmoji = emoji },
                        shape = CircleShape,
                        color = if (selectedEmoji == emoji) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        border = if (selectedEmoji == emoji) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(emoji, fontSize = 20.sp)
                        }
                    }
                }
            }

            Text(stringResource(R.string.create_group_add_members), style = SplitUpType.SectionTitle)

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = true,
                    onClick = {},
                    label = { Text(stringResource(R.string.create_group_you_creator)) },
                    shape = RoundedCornerShape(12.dp)
                )
                selectedInvitees.forEach { invite ->
                    val duplicateName = selectedInvitees.count { it.name == invite.name } > 1
                    val chipText = if (duplicateName && invite.email.contains("@")) "${invite.name} · ${invite.email}" else invite.name
                    FilterChip(
                        selected = true,
                        onClick = { removeInvite(invite) },
                        label = { Text(chipText) },
                        trailingIcon = {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.create_group_remove),
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        shape = RoundedCornerShape(12.dp)
                    )
                }
            }

            if (!contactPermissionState.status.isGranted) {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Rounded.Contacts, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            Text(stringResource(R.string.create_group_contacts_title), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        }
                        Text(
                            stringResource(R.string.create_group_contacts_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        TextButton(
                            onClick = { showContactsDisclosure = true }
                        ) {
                            Text(stringResource(R.string.create_group_grant_contacts))
                        }
                    }
                }
            }

            OutlinedTextField(
                value = memberSearchQuery,
                onValueChange = { memberSearchQuery = it },
                label = { Text(stringResource(R.string.create_group_search_label)) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                supportingText = { Text(stringResource(R.string.create_group_search_support)) }
            )

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                filteredContacts.take(5).forEach { contact ->
                    // The address decides. A name match marked the other
                    // account with the same display name as "You (Creator)",
                    // so it could not be added to the group at all (two-phone
                    // QA, 11 Dec). A name is the fallback only for a contact
                    // that carries no address.
                    val isCreator = if (contact.email.contains("@")) {
                        contact.email.equals(selfEmail, ignoreCase = true)
                    } else {
                        creatorNames.contains(contact.name.lowercase())
                    }
                    val isAlreadyAdded = isCreator ||
                            if (contact.email.contains("@")) {
                                selectedInvitees.any { it.email.equals(contact.email, ignoreCase = true) }
                            } else {
                                selectedInvitees.any { it.email.isBlank() && it.name == contact.name } ||
                                    (selectedMembers.contains(contact.name) && !allContacts.any { other ->
                                        other.name == contact.name && other.email.contains("@") && other.email != contact.email
                                    })
                            }

                    val backgroundColor = when {
                        isAlreadyAdded -> MaterialTheme.colorScheme.secondaryContainer
                        contact.isSplitUpMember -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    }

                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (!isAlreadyAdded) {
                                    addMember(contact.name, contact.email, contact.isSplitUpMember)
                                } else if (!isCreator) {
                                    removeContact(contact)
                                }
                                memberSearchQuery = ""
                            },
                        shape = RoundedCornerShape(12.dp),
                        color = backgroundColor,
                        border = if (contact.isSplitUpMember && !isAlreadyAdded) {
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
                                    Text(contact.name, style = SplitUpType.ItemTitle)
                                    if (isCreator) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                                        ) {
                                            Text(
                                                stringResource(R.string.create_group_you_creator),
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    } else if (isAlreadyAdded) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = com.finance.splitup.ui.theme.EmeraldSuccess.copy(alpha = 0.2f)
                                        ) {
                                            Text(
                                                stringResource(R.string.create_group_added),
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
                                                stringResource(R.string.create_group_on_splitup),
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onPrimary,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                                val sub = when {
                                    isCreator -> stringResource(R.string.create_group_creator)
                                    contact.isSplitUpMember -> stringResource(R.string.create_group_splitup_member)
                                    else -> stringResource(R.string.create_group_not_on_splitup, contact.email)
                                }
                                Text(sub, style = MaterialTheme.typography.bodySmall, color = if (contact.isSplitUpMember && !isAlreadyAdded) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            IconButton(onClick = {
                                if (!isAlreadyAdded) {
                                    addMember(contact.name, contact.email, contact.isSplitUpMember)
                                } else if (!isCreator) {
                                    removeContact(contact)
                                }
                                memberSearchQuery = ""
                            }) {
                                if (isCreator) {
                                    Icon(
                                        Icons.Rounded.Person,
                                        contentDescription = stringResource(R.string.create_group_creator),
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                } else if (isAlreadyAdded) {
                                    Icon(
                                        Icons.Rounded.Person,
                                        contentDescription = stringResource(R.string.create_group_added),
                                        tint = com.finance.splitup.ui.theme.EmeraldSuccess
                                    )
                                } else if (contact.isSplitUpMember) {
                                    Icon(
                                        Icons.Rounded.Add,
                                        contentDescription = stringResource(R.string.create_group_add),
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                } else {
                                    Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.create_group_add))
                                }
                            }
                        }
                    }
                }

                if (memberSearchQuery.isNotBlank() && !isExactMatch) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (!isCustomSelfOrExisting) {
                                    val custom = memberSearchQuery.trim()
                                    addMember(custom, if (custom.contains("@")) custom else "", false)
                                }
                                memberSearchQuery = ""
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
                                Text(
                                    stringResource(R.string.create_group_add_name, memberSearchQuery.trim()),
                                    style = SplitUpType.ItemTitle,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Text(
                                    if (isCustomSelfOrExisting) stringResource(R.string.create_group_already_in_group)
                                    else stringResource(R.string.create_group_custom_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                )
                            }
                            if (!isCustomSelfOrExisting) {
                                IconButton(onClick = {
                                    val custom = memberSearchQuery.trim()
                                    addMember(custom, if (custom.contains("@")) custom else "", false)
                                    memberSearchQuery = ""
                                }) {
                                    Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.create_group_add_custom))
                                }
                            }
                        }
                    }
                }
            }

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

            val createdId = createdGroupId
            if (createdId != null) {
                GroupCreatedInviteDialog(
                    memberNames = inviteNames,
                    groupName = groupName.ifBlank { "New Group" },
                    groupId = createdId,
                    inviteUrl = createdInviteUrl,
                    onDone = {
                        createdGroupId = null
                        onGroupCreated(createdId)
                    }
                )
            }

            if (errorMessage != null) {
                Text(
                    text = errorMessage!!,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.create_group_require_approval), style = SplitUpType.RowTitle)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            stringResource(R.string.create_group_require_approval_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = requireApproval,
                        onCheckedChange = { requireApproval = it }
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            Button(
                onClick = {
                    if (groupName.isBlank()) {
                        errorMessage = errorNoName
                    } else {
                        val newGroupId = viewModel.addGroup(
                            name = groupName.trim(),
                            type = groupType,
                            members = listOf("You"),
                            pendingMembers = selectedMembers,
                            memberEmails = selectedMemberEmails,
                            emoji = selectedEmoji,
                            colorHex = selectedColorHex,
                            requireApproval = requireApproval
                        )
                        if (inviteNames.isNotEmpty()) {
                            createdGroupId = newGroupId
                        } else {
                            onGroupCreated(newGroupId)
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp),
                shape = RoundedCornerShape(16.dp)
            ) {
                Icon(Icons.Rounded.GroupAdd, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.create_group_create), style = SplitUpType.CardTitle)
            }
        }
    }
}

/**
 * Invite sheet shown only after the group is saved, so the link always holds
 * the real group id. The message and the link are each shown once (#62, #63).
 */
@Composable
private fun GroupCreatedInviteDialog(
    memberNames: List<String>,
    groupName: String,
    groupId: String,
    onDone: () -> Unit,
    /** The token link from the view model. Null keeps the old link. */
    inviteUrl: String? = null
) {
    val context = LocalContext.current
    val clipboardManager = androidx.compose.ui.platform.LocalClipboardManager.current
    val names = memberNames.distinct()
    val inviteUrl = inviteUrl ?: "https://splitupfin.vercel.app/invite?groupId=$groupId"
    val greeting = names.firstOrNull()?.let { stringResource(R.string.create_group_greeting, it) }
        ?: stringResource(R.string.create_group_greeting_plain)
    val inviteMessage = stringResource(R.string.create_group_invite_message, greeting, groupName, inviteUrl)
    val who = when (names.size) {
        0 -> stringResource(R.string.create_group_they)
        1 -> names.first()
        2 -> "${names[0]} and ${names[1]}"
        else -> "${names.dropLast(1).joinToString(", ")} and ${names.last()}"
    }
    val intro = if (names.size <= 1) {
        stringResource(R.string.create_group_invite_intro_one, who)
    } else {
        stringResource(R.string.create_group_invite_intro_many, who)
    }
    val inviteCopiedHere = stringResource(R.string.create_group_invite_copied)
    val shareChooserHere = stringResource(R.string.create_group_share_chooser)
    val shareFailedHere = stringResource(R.string.create_group_share_failed)

    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(stringResource(R.string.create_group_invite_title), fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(intro, style = MaterialTheme.typography.bodyMedium)
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            clipboardManager.setText(androidx.compose.ui.text.AnnotatedString(inviteUrl))
                            UiMessage.show(inviteCopiedHere)
                        }
                ) {
                    Text(
                        text = inviteUrl,
                        modifier = Modifier.padding(10.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, inviteMessage)
                }
                try {
                    context.startActivity(Intent.createChooser(intent, shareChooserHere))
                } catch (_: Exception) {
                    UiMessage.show(shareFailedHere)
                }
                onDone()
            }) {
                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.create_group_share_invite))
            }
        },
        dismissButton = {
            TextButton(onClick = onDone) { Text(stringResource(R.string.create_group_done)) }
        }
    )
}
