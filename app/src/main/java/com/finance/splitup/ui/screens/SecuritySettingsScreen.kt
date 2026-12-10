package com.finance.splitup.ui.screens

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.biometric.BiometricManager
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.finance.splitup.data.PaymentNotificationListenerService
import com.finance.splitup.ui.components.DisclosureType
import com.finance.splitup.ui.components.ProminentDisclosureDialog
import com.finance.splitup.viewmodel.FinanceViewModel
import com.finance.splitup.data.UiMessage
import com.finance.splitup.ui.theme.SplitUpType

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SecuritySettingsScreen(
    viewModel: FinanceViewModel,
    onBack: () -> Unit,
    isGuest: Boolean = false
) {
    val context = LocalContext.current
    val activity = context as? android.app.Activity

    var isNotificationListenerActive by remember {
        mutableStateOf(PaymentNotificationListenerService.isNotificationListenerEnabled(context))
    }

    var showPinDialog by remember { mutableStateOf(false) }
    var newPinInput by remember { mutableStateOf("") }
    var confirmPinInput by remember { mutableStateOf("") }
    var pinError by remember { mutableStateOf<String?>(null) }
    var pendingBiometricEnable by remember { mutableStateOf(false) }
    var pinOnlyEnable by remember { mutableStateOf(false) }
    var showNotificationDisclosure by remember { mutableStateOf(false) }
    var showNotificationHelp by remember { mutableStateOf(false) }
    // Finding 58: the button says "Set PIN" until a PIN actually exists.
    var hasStoredPin by remember {
        mutableStateOf(
            try {
                com.finance.splitup.data.EncryptedPrefs
                    .getPreferences(context, "splitup_prefs")
                    .getString("security_pin_hash", null) != null
            } catch (_: Exception) {
                false
            }
        )
    }
    var showSignOutDevicesDialog by remember { mutableStateOf(false) }
    var detectionMode by remember {
        mutableStateOf(PaymentNotificationListenerService.getDetectionMode(context))
    }

    if (showSignOutDevicesDialog) {
        AlertDialog(
            onDismissRequest = { showSignOutDevicesDialog = false },
            title = { Text("Sign out other devices?") },
            text = { Text("Every other phone signed in to this account is signed out the next time it opens. This phone stays signed in.") },
            confirmButton = {
                TextButton(onClick = {
                    showSignOutDevicesDialog = false
                    viewModel.signOutOtherDevices { ok ->
                        UiMessage.show(
                            if (ok) "Other devices will be signed out on their next open."
                            else "Could not reach the server. Try again when online."
                        )
                    }
                }) { Text("Sign them out", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showSignOutDevicesDialog = false }) { Text("Cancel") }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Security & App Protection", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Security & App Protection Card
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Rounded.Security, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Column {
                            Text("Biometric & PIN Lock", style = SplitUpType.CardTitle)
                            Text("Secure app access on launch", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }

                    HorizontalDivider()

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Biometric Security Lock", style = SplitUpType.ItemTitleMedium)
                            Text("Require unlock on app launch", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = viewModel.isBiometricLockEnabled,
                            onCheckedChange = { enabled ->
                                if (enabled) {
                                    val fragActivity = activity as? androidx.fragment.app.FragmentActivity
                                    if (fragActivity != null) {
                                        val executor = androidx.core.content.ContextCompat.getMainExecutor(context)
                                        val biometricPrompt = androidx.biometric.BiometricPrompt(
                                            fragActivity,
                                            executor,
                                            object : androidx.biometric.BiometricPrompt.AuthenticationCallback() {
                                                override fun onAuthenticationSucceeded(result: androidx.biometric.BiometricPrompt.AuthenticationResult) {
                                                    super.onAuthenticationSucceeded(result)
                                                    UiMessage.show("Biometric verified! Now set your fallback PIN.")
                                                    pendingBiometricEnable = true
                                                    pinOnlyEnable = false
                                                    newPinInput = ""
                                                    showPinDialog = true
                                                }
                                                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                                                    super.onAuthenticationError(errorCode, errString)
                                                    UiMessage.show("Authentication failed: $errString")
                                                }
                                            }
                                        )
                                        val promptInfo = androidx.biometric.BiometricPrompt.PromptInfo.Builder()
                                            .setTitle("Biometric Authentication")
                                            .setSubtitle("Confirm your fingerprint to enable biometric lock")
                                            .setNegativeButtonText("Cancel")
                                            .build()
                                        biometricPrompt.authenticate(promptInfo)
                                    } else {
                                        // No host FragmentActivity: do not arm the lock silently.
                                        // Arm it only through a PIN the user sets here.
                                        val canUseBiometrics = BiometricManager.from(context).canAuthenticate(
                                            BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
                                        ) == BiometricManager.BIOMETRIC_SUCCESS
                                        if (canUseBiometrics) {
                                            UiMessage.show("Biometric check unavailable. Use PIN only.")
                                        } else {
                                            pendingBiometricEnable = true
                                            pinOnlyEnable = true
                                            newPinInput = ""
                                            showPinDialog = true
                                        }
                                    }
                                } else {
                                    viewModel.toggleBiometricLock(false)
                                    UiMessage.show("Biometric lock disabled")
                                }
                            }
                        )
                    }

                    if (!viewModel.isBiometricLockEnabled) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Use PIN only", style = SplitUpType.ItemTitleMedium)
                                Text(
                                    "Lock with a 4-digit PIN, without a fingerprint",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = false,
                                onCheckedChange = { enabled ->
                                    if (enabled) {
                                        pendingBiometricEnable = true
                                        pinOnlyEnable = true
                                        newPinInput = ""
                                        showPinDialog = true
                                    }
                                }
                            )
                        }
                    }

                    if (viewModel.isBiometricLockEnabled) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Lock Timeout Delay", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                val timeouts = listOf(0 to "Immediately", 1 to "1 Min", 5 to "5 Mins", 15 to "15 Mins")
                                timeouts.forEach { (mins, label) ->
                                    FilterChip(
                                        selected = viewModel.biometricLockTimeoutMins == mins,
                                        onClick = { viewModel.updateBiometricLockTimeout(mins) },
                                        label = { Text(label, fontSize = 11.sp) },
                                        shape = RoundedCornerShape(10.dp)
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
                        Column(modifier = Modifier.weight(1f)) {
                            Text("4-Digit Security PIN", style = SplitUpType.ItemTitleMedium)
                            Text("Fallback PIN for unlocking", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        OutlinedButton(
                            onClick = {
                                // A first PIN also arms the lock, as the old link did.
                                pendingBiometricEnable = !hasStoredPin
                                pinOnlyEnable = !hasStoredPin
                                newPinInput = ""
                                showPinDialog = true
                            },
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(if (hasStoredPin) "Change PIN" else "Set PIN")
                        }
                    }
                }
            }

            // Payment Notification Detector Card
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Rounded.NotificationsActive, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Column {
                            Text("Payment Auto-Detector", style = SplitUpType.CardTitle)
                            Text("Detect bank/UPI payment notifications", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }

                    HorizontalDivider()

                    Text(
                        text = "SplitUp reads bank and wallet notifications on this phone to spot payments. Nothing leaves your device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
                    )
                    TextButton(
                        onClick = { showNotificationHelp = true },
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Text("How to enable", fontSize = 12.sp)
                    }

                    Button(
                        onClick = {
                            // Prominent disclosure with explicit consent must be shown
                            // BEFORE the user is sent to grant Notification Listener
                            // access (Google Play policy requirement).
                            showNotificationDisclosure = true
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text(if (isNotificationListenerActive) "Notification Access Enabled (Tap to Manage)" else "Grant Notification Access")
                    }

                    HorizontalDivider()

                    // Finding #50: a guest never signed in, so there are no other
                    // devices to sign out.
                    if (!isGuest) {
                    // Gap #7: cut a lost or old phone off from the account.
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Other devices", style = SplitUpType.ItemTitleMedium)
                        Text(
                            "Signs you out on every other phone the next time it opens. This phone stays signed in.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            onClick = { showSignOutDevicesDialog = true },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text("Sign out other devices")
                        }
                    }
                    }

                    HorizontalDivider()

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("When a payment is detected", style = SplitUpType.ItemTitleMedium)
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            SegmentedButton(
                                selected = detectionMode == PaymentNotificationListenerService.MODE_REVIEW,
                                onClick = {
                                    detectionMode = PaymentNotificationListenerService.MODE_REVIEW
                                    PaymentNotificationListenerService.setDetectionMode(context, detectionMode)
                                },
                                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
                            ) {
                                Text("Ask me first")
                            }
                            SegmentedButton(
                                selected = detectionMode == PaymentNotificationListenerService.MODE_AUTO,
                                onClick = {
                                    detectionMode = PaymentNotificationListenerService.MODE_AUTO
                                    PaymentNotificationListenerService.setDetectionMode(context, detectionMode)
                                },
                                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
                            ) {
                                Text("Auto-save")
                            }
                        }
                        Text(
                            text = if (detectionMode == PaymentNotificationListenerService.MODE_AUTO)
                                "Detected payments are saved straight to your Personal expenses (with a confirmation notification). You can always edit or delete them later."
                            else
                                "Detected payments queue up in the review list — you decide which ones to add.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    if (showNotificationHelp) {
        AlertDialog(
            onDismissRequest = { showNotificationHelp = false },
            title = { Text("How to enable notification access", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Open Phone Settings > Apps > SplitUp. Tap the three dots at the top right and choose 'Allow restricted settings'.")
                    Text("Then open Settings > Notifications > Notification access and switch SplitUp on. Android 13 and later hide this setting until you allow it.")
                }
            },
            confirmButton = {
                TextButton(onClick = { showNotificationHelp = false }) { Text("Got it") }
            }
        )
    }

    if (showNotificationDisclosure) {
        ProminentDisclosureDialog(
            type = DisclosureType.NotificationAccess,
            onConfirm = {
                showNotificationDisclosure = false
                try {
                    context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                } catch (_: Exception) {
                    UiMessage.show("Unable to open Notification Access settings")
                }
            },
            onDismiss = { showNotificationDisclosure = false }
        )
    }

    if (showPinDialog) {
        AlertDialog(
            onDismissRequest = { 
                showPinDialog = false 
                pendingBiometricEnable = false
                newPinInput = ""
                confirmPinInput = ""
                pinError = null
            },
            title = { Text(if (pinOnlyEnable) "Set Security PIN" else if (pendingBiometricEnable) "Set Fallback PIN to Enable Biometrics" else "Set 4-Digit Security PIN", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        if (pinOnlyEnable) "This PIN protects the app on launch. Enter and confirm a 4-digit numeric PIN to activate the lock:"
                        else if (pendingBiometricEnable) "Please enter and confirm a 4-digit numeric PIN as a fallback unlock method before biometric lock is activated:"
                        else "Please enter and confirm a 4-digit numeric PIN for fallback unlocking:"
                    )
                    OutlinedTextField(
                        value = newPinInput,
                        onValueChange = { if (it.length <= 4 && it.all { char -> char.isDigit() }) newPinInput = it },
                        label = { Text("4-Digit PIN") },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        singleLine = true,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword),
                        visualTransformation = PasswordVisualTransformation()
                    )
                    OutlinedTextField(
                        value = confirmPinInput,
                        onValueChange = { if (it.length <= 4 && it.all { char -> char.isDigit() }) confirmPinInput = it },
                        label = { Text("Confirm 4-Digit PIN") },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        singleLine = true,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword),
                        visualTransformation = PasswordVisualTransformation()
                    )
                    if (pinError != null) {
                        Text(pinError!!, color = MaterialTheme.colorScheme.error, style = SplitUpType.ChipLabel)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newPinInput.length == 4 && confirmPinInput.length == 4) {
                            if (com.finance.splitup.data.PinSecurity.isWeakPin(newPinInput)) {
                                // Gap #6: refuse a PIN that is guessed in seconds.
                                pinError = "That PIN is too easy to guess. Do not repeat one digit or use four digits in a row."
                            } else if (newPinInput == confirmPinInput) {
                                val hashed = com.finance.splitup.data.PinSecurity.hash(newPinInput)
                                    ?: com.finance.splitup.data.PinSecurity.legacyHash(newPinInput)
                                val prefs = com.finance.splitup.data.EncryptedPrefs.getPreferences(context, "splitup_prefs")
                                prefs.edit().putString("security_pin_hash", hashed).apply()
                                
                                hasStoredPin = true
                                if (pendingBiometricEnable) {
                                    viewModel.toggleBiometricLock(true)
                                    pendingBiometricEnable = false
                                    val pinOnly = pinOnlyEnable
                                    pinOnlyEnable = false
                                    UiMessage.show(
                                        if (pinOnly) "Security PIN activated. The app locks on launch."
                                        else "Biometric lock & fallback PIN activated successfully!"
                                    )
                                } else {
                                    UiMessage.show("Security PIN updated & hashed successfully!")
                                }
                                showPinDialog = false
                                newPinInput = ""
                                confirmPinInput = ""
                                pinError = null
                            } else {
                                pinError = "PINs do not match. Please try again."
                            }
                        } else {
                            pinError = "PIN must be exactly 4 digits."
                        }
                    }
                ) {
                    Text("Save PIN")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { 
                        showPinDialog = false 
                        pendingBiometricEnable = false
                        newPinInput = ""
                        confirmPinInput = ""
                        pinError = null
                    }
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}
