package com.finance.splitup.ui.screens

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import com.finance.splitup.R
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.finance.splitup.data.SampleContacts
import com.finance.splitup.viewmodel.FinanceViewModel
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.isGranted
import com.google.accompanist.permissions.rememberPermissionState
import com.finance.splitup.data.UiMessage
import com.finance.splitup.ui.components.DisclosureType
import com.finance.splitup.ui.components.ProminentDisclosureDialog
import com.finance.splitup.ui.theme.SplitUpType

@OptIn(ExperimentalMaterial3Api::class, ExperimentalPermissionsApi::class)
@Composable
fun FindFriendsScreen(
    viewModel: FinanceViewModel,
    onBack: () -> Unit,
    onSignIn: () -> Unit = {}
) {
    val context = LocalContext.current
    val contactPermissionState = rememberPermissionState(permission = android.Manifest.permission.READ_CONTACTS)
    val registeredEmails by viewModel.registeredUserEmails.collectAsState()
    val registeredCloudUsers by viewModel.registeredUsers.collectAsState()

    var searchQuery by remember { mutableStateOf("") }
    var showContactsDisclosure by remember { mutableStateOf(false) }
    // R54: look up known contacts and typed emails by exact document id.
    LaunchedEffect(contactPermissionState.status.isGranted) {
        if (contactPermissionState.status.isGranted) {
            val emails = SampleContacts.loadDeviceContacts(context).map { it.email }
            viewModel.lookupUsersByEmails(emails)
        }
    }
    LaunchedEffect(searchQuery) {
        if (searchQuery.contains('@')) viewModel.lookupUsersByEmails(listOf(searchQuery))
    }

    val allContacts = remember(contactPermissionState.status.isGranted, registeredCloudUsers, searchQuery) {
        val deviceList = if (contactPermissionState.status.isGranted) {
            SampleContacts.loadDeviceContacts(context)
        } else {
            emptyList()
        }
        val deviceEmails = deviceList.map { it.email.lowercase() }.toSet()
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
        (deviceListFiltered + visibleCloudUsers).distinctBy { it.email.lowercase() }
    }

    val contactsWithStatus = remember(allContacts, registeredEmails) {
        allContacts.map { contact ->
            val isRegistered = contact.email.lowercase() in registeredEmails || contact.email.endsWith("@splitup.app") || contact.email.endsWith("@splitup.finance") || contact.email.contains("splitup")
            contact.copy(isSplitUpMember = isRegistered)
        }
    }

    val filteredContacts = remember(searchQuery, contactsWithStatus) {
        if (searchQuery.isBlank()) {
            contactsWithStatus
        } else {
            contactsWithStatus.filter {
                it.name.contains(searchQuery, ignoreCase = true) || it.email.contains(searchQuery, ignoreCase = true)
            }
        }
    }

    val onSplitUp = filteredContacts.filter { it.isSplitUpMember }
    val inviteOthers = filteredContacts.filter { !it.isSplitUpMember }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.friends_title), style = SplitUpType.ScreenSubtitleStrong) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.friends_back))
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
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            val isSignedInForSearch = remember {
                try { com.google.firebase.auth.FirebaseAuth.getInstance().currentUser != null } catch (_: Exception) { false }
            }
            if (!isSignedInForSearch) {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.Person, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text(
                                stringResource(R.string.friends_guest_text),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                        Button(
                            onClick = onSignIn,
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary)
                        ) {
                            Text(stringResource(R.string.friends_sign_in))
                        }
                    }
                }
            }

            if (!contactPermissionState.status.isGranted && isSignedInForSearch) {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f))
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.Security, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text(stringResource(R.string.friends_contacts_title), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                        Text(
                            stringResource(R.string.friends_contacts_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                        )
                        Button(
                            onClick = { showContactsDisclosure = true },
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary)
                        ) {
                            Text(stringResource(R.string.friends_allow_contacts))
                        }
                    }
                }
            }

            if (showContactsDisclosure) {
                ProminentDisclosureDialog(
                    type = DisclosureType.ContactsAccess,
                    onConfirm = {
                        showContactsDisclosure = false
                        try { contactPermissionState.launchPermissionRequest() } catch (_: Exception) {}
                    },
                    onDismiss = { showContactsDisclosure = false }
                )
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                label = { Text(stringResource(R.string.friends_search_hint)) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp)
            )

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (onSplitUp.isNotEmpty()) {
                    item {
                        Text(stringResource(R.string.friends_on_splitup_header, onSplitUp.size), style = SplitUpType.CardTitle, color = MaterialTheme.colorScheme.primary)
                    }
                    items(onSplitUp, key = { it.email }) { contact ->
                        Surface(
                            modifier = Modifier.animateItem().fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                    MemberAvatar(name = contact.name, size = 40.dp)
                                    Column {
                                        Text(contact.name, style = SplitUpType.RowTitle)
                                        Text(contact.email, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.primary
                                ) {
                                    Text(
                                        stringResource(R.string.friends_on_splitup_badge),
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }

                if (inviteOthers.isNotEmpty()) {
                    item {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(stringResource(R.string.friends_invite_header, inviteOthers.size), style = SplitUpType.CardTitle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    items(inviteOthers, key = { it.email }) { contact ->
                        // Read at composition: a language change updates them, and a
                        // click handler cannot call stringResource itself.
                        val inviteMessageFormat = stringResource(R.string.friends_invite_message, "%1\$s", "%2\$s")
                        val inviteChooser = stringResource(R.string.friends_invite_chooser)
                        val shareFailedText = stringResource(R.string.friends_share_failed)
                        Surface(
                            modifier = Modifier.animateItem().fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                    MemberAvatar(name = contact.name, size = 40.dp)
                                    Column {
                                        Text(contact.name, style = SplitUpType.RowTitle)
                                        Text(contact.email, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                OutlinedButton(
                                    onClick = {
                                        // WhatsApp suppresses custom schemes, so share the
                                        // https link — the landing page shows the app-open banner.
                                        // Sender identity params let the recipient's app add the
                                        // sender to Recent Friends automatically.
                                        val senderEmail = java.net.URLEncoder.encode(viewModel.currentUserEmail.ifBlank { "" }, "UTF-8")
                                        val senderName = java.net.URLEncoder.encode(viewModel.currentUserName.ifBlank { "" }, "UTF-8")
                                        val inviteUrl = "https://splitupfin.vercel.app/invite?email=$senderEmail&name=$senderName"
                                        val inviteText = String.format(inviteMessageFormat, contact.name, inviteUrl)
                                        val intent = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, inviteText)
                                        }
                                        try {
                                            context.startActivity(Intent.createChooser(intent, inviteChooser))
                                        } catch (_: Exception) {
                                            UiMessage.show(shareFailedText)
                                        }
                                    },
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(stringResource(R.string.friends_invite), style = SplitUpType.Caption)
                                }
                            }
                        }
                    }
                }

                if (filteredContacts.isEmpty()) {
                    item {
                        com.finance.splitup.ui.components.EmptyStateComponent(
                            icon = Icons.Rounded.PersonSearch,
                            title = stringResource(R.string.friends_empty_title),
                            description = when {
                                !isSignedInForSearch -> stringResource(R.string.friends_empty_guest)
                                searchQuery.isNotBlank() -> stringResource(R.string.friends_empty_search, searchQuery)
                                else -> stringResource(R.string.friends_empty_permission)
                            }
                        )
                    }
                }
            }
        }
    }
}
