package com.finance.splitup.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.finance.splitup.R
import com.finance.splitup.viewmodel.AuthViewModel
import com.finance.splitup.viewmodel.FinanceViewModel
import com.finance.splitup.data.UiMessage
import com.finance.splitup.ui.theme.SplitUpType

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditProfileScreen(
    viewModel: FinanceViewModel,
    authViewModel: AuthViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val currentUser = try {
        com.google.firebase.auth.FirebaseAuth.getInstance().currentUser
    } catch (_: Exception) {
        null
    }
    val authState by authViewModel.authState.collectAsState()
    val isGuest = currentUser == null || authState is com.finance.splitup.viewmodel.AuthState.LocalDemo
    val firebaseEmail = currentUser?.email
    val userEmail = if (isGuest || firebaseEmail.isNullOrBlank()) "user@splitupfin.vercel.app" else firebaseEmail
    var displayName by remember { mutableStateOf(currentUser?.displayName ?: userEmail.substringBefore("@")) }

    val isGoogleUser = remember(currentUser) {
        currentUser?.providerData?.any { it.providerId == "google.com" } == true
    }

    val userProfile by viewModel.userProfile.collectAsState()
    var upiVpa by remember(userProfile) { mutableStateOf(userProfile.upiVpa) }
    var paypalHandle by remember(userProfile) { mutableStateOf(userProfile.paypalHandle) }
    var venmoHandle by remember(userProfile) { mutableStateOf(userProfile.venmoHandle) }
    var revolutHandle by remember(userProfile) { mutableStateOf(userProfile.revolutHandle) }

    var showPayPalLoginDialog by remember { mutableStateOf(false) }
    var newPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var sendEmailOnPasswordChange by remember { mutableStateOf(true) }
    var isLoading by remember { mutableStateOf(false) }

    val userInitials = remember(displayName) { getInitials(displayName) }

    // Read once at composition: the click handlers below are not composable.
    val securityAlertTitle = stringResource(R.string.profile_security_alert_title)
    val securityAlertBody = stringResource(R.string.profile_security_alert_body)
    val securityAlertBodyEmail = stringResource(R.string.profile_security_alert_body_email)
    val profileSavedToast = stringResource(R.string.profile_saved_toast)
    val passwordSavedToast = stringResource(R.string.profile_password_saved_toast)
    val passwordMismatch = stringResource(R.string.profile_pwd_mismatch)
    val upiCopiedToast = stringResource(R.string.profile_upi_copied)
    val paypalCopiedToast = stringResource(R.string.profile_paypal_copied)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.profile_title), style = SplitUpType.ScreenSubtitle) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.profile_back_cd))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // Header Avatar & QR button
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(60.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(text = userInitials, color = MaterialTheme.colorScheme.onPrimary, style = SplitUpType.ScreenSubtitleStrong)
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = displayName.ifBlank { stringResource(R.string.profile_user_fallback) }, style = SplitUpType.SectionTitle, color = MaterialTheme.colorScheme.onPrimaryContainer, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            Text(text = userEmail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        }
                    }
                }
            }

            Text(stringResource(R.string.profile_account_details), style = SplitUpType.SectionTitle)

            OutlinedTextField(
                value = displayName,
                onValueChange = { displayName = it },
                label = { Text(stringResource(R.string.profile_display_name)) },
                leadingIcon = { Icon(Icons.Rounded.Person, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp)
            )

            OutlinedTextField(
                value = userEmail,
                onValueChange = {},
                enabled = false,
                label = { Text(stringResource(R.string.profile_email_label)) },
                leadingIcon = { Icon(Icons.Rounded.Email, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp)
            )

            if (isGoogleUser) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Rounded.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(
                            stringResource(R.string.profile_google_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                Text(stringResource(R.string.profile_change_password), style = SplitUpType.SectionTitle)

                OutlinedTextField(
                    value = newPassword,
                    onValueChange = { newPassword = it },
                    label = { Text(stringResource(R.string.profile_new_password)) },
                    leadingIcon = { Icon(Icons.Rounded.Lock, contentDescription = null) },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp)
                )

                OutlinedTextField(
                    value = confirmPassword,
                    onValueChange = { confirmPassword = it },
                    label = { Text(stringResource(R.string.profile_confirm_password)) },
                    leadingIcon = { Icon(Icons.Rounded.Lock, contentDescription = null) },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp)
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { sendEmailOnPasswordChange = !sendEmailOnPasswordChange }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.MarkEmailRead, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                        Text(stringResource(R.string.profile_send_email_toggle), style = MaterialTheme.typography.bodyMedium)
                    }
                    Switch(
                        checked = sendEmailOnPasswordChange,
                        onCheckedChange = { sendEmailOnPasswordChange = it }
                    )
                }
            }

            Text(stringResource(R.string.profile_payment_handles), style = SplitUpType.SectionTitle)

            OutlinedTextField(
                value = upiVpa,
                onValueChange = { upiVpa = it },
                label = { Text(stringResource(R.string.profile_upi_label)) },
                leadingIcon = { Icon(Icons.Rounded.Payment, contentDescription = null) },
                trailingIcon = if (upiVpa.isNotBlank()) {
                    {
                        IconButton(
                            onClick = {
                                val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                val clip = android.content.ClipData.newPlainText("UPI VPA", upiVpa)
                                clipboard.setPrimaryClip(clip)
                                UiMessage.show(upiCopiedToast)
                            }
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = stringResource(R.string.profile_upi_copy_cd), modifier = Modifier.size(18.dp))
                        }
                    }
                } else null,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = paypalHandle,
                    onValueChange = { paypalHandle = it },
                    label = { Text(stringResource(R.string.profile_paypal_label)) },
                    leadingIcon = { Icon(Icons.Rounded.AccountBalanceWallet, contentDescription = null) },
                    trailingIcon = if (paypalHandle.isNotBlank()) {
                        {
                            IconButton(
                                onClick = {
                                    val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                    val clip = android.content.ClipData.newPlainText("PayPal Handle", paypalHandle)
                                    clipboard.setPrimaryClip(clip)
                                    UiMessage.show(paypalCopiedToast)
                                },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = stringResource(R.string.profile_paypal_copy_cd), modifier = Modifier.size(18.dp))
                            }
                        }
                    } else null,
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(16.dp)
                )

                OutlinedButton(
                    onClick = { showPayPalLoginDialog = true },
                    modifier = Modifier.heightIn(min = 56.dp),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Icon(Icons.Rounded.Login, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.profile_connect), style = SplitUpType.ChipLabel)
                }
            }

            if (showPayPalLoginDialog) {
                PayPalLoginDialog(
                    onDismiss = { showPayPalLoginDialog = false },
                    onPayPalHandleRetrieved = { handle ->
                        paypalHandle = handle
                    }
                )
            }

            OutlinedTextField(
                value = venmoHandle,
                onValueChange = { venmoHandle = it },
                label = { Text(stringResource(R.string.profile_venmo_label)) },
                leadingIcon = { Icon(Icons.Rounded.Badge, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp)
            )

            OutlinedTextField(
                value = revolutHandle,
                onValueChange = { revolutHandle = it },
                label = { Text(stringResource(R.string.profile_revolut_label)) },
                leadingIcon = { Icon(Icons.Rounded.CreditCard, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp)
            )

            Spacer(modifier = Modifier.height(10.dp))

            Button(
                onClick = {
                    isLoading = true
                    viewModel.updateUserProfile(upiVpa, paypalHandle, venmoHandle, revolutHandle)
                    
                    val oldName = currentUser?.displayName ?: ""
                    if (displayName.isNotBlank() && displayName != oldName) {
                        authViewModel.updateDisplayName(
                            newName = displayName,
                            onSuccess = {
                                viewModel.syncUserDisplayNameChange(oldName, displayName)
                                if (!isGoogleUser && newPassword.isNotBlank()) {
                                    if (newPassword == confirmPassword) {
                                        authViewModel.updatePassword(
                                            newPassword = newPassword,
                                            sendEmailNotification = sendEmailOnPasswordChange,
                                            onSuccess = {
                                                isLoading = false
                                                viewModel.postSystemNotification(
                                                    securityAlertTitle,
                                                    if (sendEmailOnPasswordChange) securityAlertBodyEmail else securityAlertBody,
                                                    FinanceViewModel.CHANNEL_SECURITY_ALERTS
                                                )
                                                UiMessage.show(profileSavedToast)
                                                onBack()
                                            },
                                            onError = { err ->
                                                isLoading = false
                                                UiMessage.showLong(err)
                                            }
                                        )
                                    } else {
                                        isLoading = false
                                        UiMessage.show(passwordMismatch)
                                    }
                                } else {
                                    isLoading = false
                                    UiMessage.show(profileSavedToast)
                                    onBack()
                                }
                            },
                            onError = { err ->
                                isLoading = false
                                UiMessage.showLong(err)
                            }
                        )
                    } else if (!isGoogleUser && newPassword.isNotBlank()) {
                        if (newPassword == confirmPassword) {
                            authViewModel.updatePassword(
                                newPassword = newPassword,
                                sendEmailNotification = sendEmailOnPasswordChange,
                                onSuccess = {
                                    isLoading = false
                                    viewModel.postSystemNotification(
                                        securityAlertTitle,
                                        if (sendEmailOnPasswordChange) securityAlertBodyEmail else securityAlertBody,
                                        FinanceViewModel.CHANNEL_SECURITY_ALERTS
                                    )
                                    UiMessage.show(passwordSavedToast)
                                    onBack()
                                },
                                onError = { err ->
                                    isLoading = false
                                    UiMessage.showLong(err)
                                }
                            )
                        } else {
                            isLoading = false
                            UiMessage.show(passwordMismatch)
                        }
                    } else {
                        isLoading = false
                        UiMessage.show(profileSavedToast)
                        onBack()
                    }
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                shape = RoundedCornerShape(16.dp),
                enabled = !isLoading
            ) {
                if (isLoading) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), color = MaterialTheme.colorScheme.onPrimary)
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.Save, contentDescription = null)
                        Text(stringResource(R.string.profile_save), style = SplitUpType.CardTitle)
                    }
                }
            }
        }
    }


}
