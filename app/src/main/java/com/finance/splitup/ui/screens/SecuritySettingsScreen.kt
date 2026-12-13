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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.finance.splitup.R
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

    // Text read at composition, so the handlers below follow a language change.
    val signOutDone = stringResource(R.string.security_signout_devices_done)
    val signOutFailed = stringResource(R.string.security_signout_devices_failed)
    val biometricVerified = stringResource(R.string.security_biometric_verified)
    val authFailed = stringResource(R.string.security_auth_failed)
    val promptTitle = stringResource(R.string.security_prompt_title)
    val promptSubtitle = stringResource(R.string.security_prompt_subtitle)
    val cancelLabel = stringResource(R.string.security_cancel)
    val biometricUnavailable = stringResource(R.string.security_biometric_unavailable)
    val biometricDisabled = stringResource(R.string.security_biometric_disabled)
    val pinActivated = stringResource(R.string.security_pin_activated)
    val pinBiometricActivated = stringResource(R.string.security_pin_biometric_activated)
    val pinUpdated = stringResource(R.string.security_pin_updated)
    val pinWeak = stringResource(R.string.security_pin_weak)
    val pinMismatch = stringResource(R.string.security_pin_mismatch)
    val pinLength = stringResource(R.string.security_pin_length)
    val settingsUnavailable = stringResource(R.string.security_settings_unavailable)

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
            title = { Text(stringResource(R.string.security_signout_devices_title)) },
            text = { Text(stringResource(R.string.security_signout_devices_body)) },
            confirmButton = {
                TextButton(onClick = {
                    showSignOutDevicesDialog = false
                    viewModel.signOutOtherDevices { ok ->
                        UiMessage.show(if (ok) signOutDone else signOutFailed)
                    }
                }) { Text(stringResource(R.string.security_signout_them), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showSignOutDevicesDialog = false }) {
                    Text(stringResource(R.string.security_cancel))
                }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.security_title), fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.security_back)
                        )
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
                            Text(stringResource(R.string.security_lock_title), style = SplitUpType.CardTitle)
                            Text(stringResource(R.string.security_lock_sub), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }

                    HorizontalDivider()

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.security_biometric), style = SplitUpType.ItemTitleMedium)
                            Text(stringResource(R.string.security_biometric_sub), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                                                    UiMessage.show(biometricVerified)
                                                    pendingBiometricEnable = true
                                                    pinOnlyEnable = false
                                                    newPinInput = ""
                                                    showPinDialog = true
                                                }
                                                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                                                    super.onAuthenticationError(errorCode, errString)
                                                    UiMessage.show(
                                                        String.format(authFailed, errString.toString())
                                                    )
                                                }
                                            }
                                        )
                                        val promptInfo = androidx.biometric.BiometricPrompt.PromptInfo.Builder()
                                            .setTitle(promptTitle)
                                            .setSubtitle(promptSubtitle)
                                            .setNegativeButtonText(cancelLabel)
                                            .build()
                                        biometricPrompt.authenticate(promptInfo)
                                    } else {
                                        // No host FragmentActivity: do not arm the lock silently.
                                        // Arm it only through a PIN the user sets here.
                                        val canUseBiometrics = BiometricManager.from(context).canAuthenticate(
                                            BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
                                        ) == BiometricManager.BIOMETRIC_SUCCESS
                                        if (canUseBiometrics) {
                                            UiMessage.show(biometricUnavailable)
                                        } else {
                                            pendingBiometricEnable = true
                                            pinOnlyEnable = true
                                            newPinInput = ""
                                            showPinDialog = true
                                        }
                                    }
                                } else {
                                    viewModel.toggleBiometricLock(false)
                                    UiMessage.show(biometricDisabled)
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
                                Text(stringResource(R.string.security_pin_only), style = SplitUpType.ItemTitleMedium)
                                Text(
                                    stringResource(R.string.security_pin_only_sub),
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
                            Text(stringResource(R.string.security_timeout), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                val timeouts = listOf(
                                    0 to stringResource(R.string.security_timeout_immediately),
                                    1 to stringResource(R.string.security_timeout_1),
                                    5 to stringResource(R.string.security_timeout_5),
                                    15 to stringResource(R.string.security_timeout_15)
                                )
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
                            Text(stringResource(R.string.security_pin_title), style = SplitUpType.ItemTitleMedium)
                            Text(stringResource(R.string.security_pin_sub), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                            Text(
                                if (hasStoredPin) stringResource(R.string.security_change_pin)
                                else stringResource(R.string.security_set_pin)
                            )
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
                            Text(stringResource(R.string.security_detector_title), style = SplitUpType.CardTitle)
                            Text(stringResource(R.string.security_detector_sub), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }

                    HorizontalDivider()

                    Text(
                        text = stringResource(R.string.security_detector_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
                    )
                    TextButton(
                        onClick = { showNotificationHelp = true },
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Text(stringResource(R.string.security_how_to_enable), fontSize = 12.sp)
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
                        Text(
                            if (isNotificationListenerActive) stringResource(R.string.security_notification_on)
                            else stringResource(R.string.security_notification_off)
                        )
                    }

                    HorizontalDivider()

                    // Finding #50: a guest never signed in, so there are no other
                    // devices to sign out.
                    if (!isGuest) {
                    // Gap #7: cut a lost or old phone off from the account.
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.security_other_devices), style = SplitUpType.ItemTitleMedium)
                        Text(
                            stringResource(R.string.security_other_devices_sub),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            onClick = { showSignOutDevicesDialog = true },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text(stringResource(R.string.security_other_devices_button))
                        }
                    }
                    }

                    HorizontalDivider()

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.security_when_detected), style = SplitUpType.ItemTitleMedium)
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            SegmentedButton(
                                selected = detectionMode == PaymentNotificationListenerService.MODE_REVIEW,
                                onClick = {
                                    detectionMode = PaymentNotificationListenerService.MODE_REVIEW
                                    PaymentNotificationListenerService.setDetectionMode(context, detectionMode)
                                },
                                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
                            ) {
                                Text(stringResource(R.string.security_mode_review))
                            }
                            SegmentedButton(
                                selected = detectionMode == PaymentNotificationListenerService.MODE_AUTO,
                                onClick = {
                                    detectionMode = PaymentNotificationListenerService.MODE_AUTO
                                    PaymentNotificationListenerService.setDetectionMode(context, detectionMode)
                                },
                                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
                            ) {
                                Text(stringResource(R.string.security_mode_auto))
                            }
                        }
                        Text(
                            text = if (detectionMode == PaymentNotificationListenerService.MODE_AUTO)
                                stringResource(R.string.security_mode_auto_body)
                            else
                                stringResource(R.string.security_mode_review_body),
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
            title = { Text(stringResource(R.string.security_help_title), fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(stringResource(R.string.security_help_step1))
                    Text(stringResource(R.string.security_help_step2))
                }
            },
            confirmButton = {
                TextButton(onClick = { showNotificationHelp = false }) {
                    Text(stringResource(R.string.security_got_it))
                }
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
                    UiMessage.show(settingsUnavailable)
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
            title = {
                Text(
                    if (pinOnlyEnable) stringResource(R.string.security_dialog_set_pin_only)
                    else if (pendingBiometricEnable) stringResource(R.string.security_dialog_set_fallback)
                    else stringResource(R.string.security_dialog_set_standard),
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        if (pinOnlyEnable) stringResource(R.string.security_pin_body_only)
                        else if (pendingBiometricEnable) stringResource(R.string.security_pin_body_fallback)
                        else stringResource(R.string.security_pin_body_standard)
                    )
                    OutlinedTextField(
                        value = newPinInput,
                        onValueChange = { if (it.length <= 4 && it.all { char -> char.isDigit() }) newPinInput = it },
                        label = { Text(stringResource(R.string.security_pin_field)) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        singleLine = true,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword),
                        visualTransformation = PasswordVisualTransformation()
                    )
                    OutlinedTextField(
                        value = confirmPinInput,
                        onValueChange = { if (it.length <= 4 && it.all { char -> char.isDigit() }) confirmPinInput = it },
                        label = { Text(stringResource(R.string.security_pin_confirm_field)) },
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
                                pinError = pinWeak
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
                                        if (pinOnly) pinActivated else pinBiometricActivated
                                    )
                                } else {
                                    UiMessage.show(pinUpdated)
                                }
                                showPinDialog = false
                                newPinInput = ""
                                confirmPinInput = ""
                                pinError = null
                            } else {
                                pinError = pinMismatch
                            }
                        } else {
                            pinError = pinLength
                        }
                    }
                ) {
                    Text(stringResource(R.string.security_save_pin))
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
                    Text(stringResource(R.string.security_cancel))
                }
            }
        )
    }
}
