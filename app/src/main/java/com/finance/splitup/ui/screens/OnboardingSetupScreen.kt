package com.finance.splitup.ui.screens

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
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.finance.splitup.R
import com.finance.splitup.data.Currencies
import com.finance.splitup.data.ExpenseCategories
import com.finance.splitup.viewmodel.FinanceViewModel
import com.finance.splitup.data.UiMessage
import com.finance.splitup.ui.theme.SplitUpType

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnboardingSetupScreen(
    viewModel: FinanceViewModel,
    onSetupComplete: () -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val prefs = remember { com.finance.splitup.data.EncryptedPrefs.getPreferences(context, "splitup_prefs") }
    val currentUserId = remember {
        try { com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid ?: "guest" } catch (_: Exception) { "guest" }
    }

    // Financial Profile & Budgets State
    var selectedCurrency by remember { mutableStateOf(Currencies.EUR) }
    val currencySymbol = remember(selectedCurrency) { Currencies.getSymbol(selectedCurrency) }
    var currencySearchQuery by remember { mutableStateOf("") }
    var foodBudget by remember { mutableStateOf("400") }
    var transportBudget by remember { mutableStateOf("200") }
    var shoppingBudget by remember { mutableStateOf("300") }
    var billsBudget by remember { mutableStateOf("250") }
    var entertainmentBudget by remember { mutableStateOf("150") }

    var upiVpa by remember { mutableStateOf("") }
    var paypalHandle by remember { mutableStateOf("") }
    var showPayPalLoginDialog by remember { mutableStateOf(false) }
    var enableBiometrics by remember { mutableStateOf(false) }
    var showPinDialog by remember { mutableStateOf(false) }
    var newPinInput by remember { mutableStateOf("") }
    var confirmPinInput by remember { mutableStateOf("") }
    var pinError by remember { mutableStateOf<String?>(null) }

    var expandedCurrency by remember { mutableStateOf(false) }
    val coroutineScope = rememberCoroutineScope()

    // Read once at composition, so the messages below follow the device language.
    val welcomeBackText = stringResource(R.string.onboarding_welcome_back)
    val setupDoneText = stringResource(R.string.onboarding_setup_done)
    val pinTooEasy = stringResource(R.string.onboarding_pin_too_easy)
    val pinMismatch = stringResource(R.string.onboarding_pin_mismatch)
    val pinLength = stringResource(R.string.onboarding_pin_length)
    val pinSaved = stringResource(R.string.onboarding_pin_saved)

    fun completeOnboarding(saveProfile: Boolean = true) {
        // Destructive-write guard: if the cloud says this account ALREADY
        // onboarded (reinstall, device switch, or a mistimed check), the setup
        // form holds defaults — writing them would clobber the user's real
        // budgets and profile. Just mark onboarding complete.
        coroutineScope.launch {
            val alreadyOnboarded = try {
                val currentUser = try { com.google.firebase.auth.FirebaseAuth.getInstance().currentUser } catch (_: Exception) { null }
                if (currentUser != null) {
                    com.google.firebase.firestore.FirebaseFirestore.getInstance()
                        .collection("users").document(currentUser.uid).get().await()
                        .let { it.exists() && (it.getBoolean("isOnboardingCompleted") == true || it.getBoolean("has_completed_onboarding") == true) }
                } else false
            } catch (_: Exception) { false }

            if (alreadyOnboarded) {
                prefs.edit()
                    .putBoolean("has_completed_onboarding_$currentUserId", true)
                    .putBoolean("has_completed_onboarding", true)
                    .apply()
                UiMessage.show(welcomeBackText)
                onSetupComplete()
                return@launch
            }

            if (saveProfile) {
                viewModel.updateDefaultCurrency(selectedCurrency)
                viewModel.updateBudget(ExpenseCategories.FOOD, parseBudgetLimit(foodBudget) ?: 400.0)
                viewModel.updateBudget(ExpenseCategories.TRANSPORT, parseBudgetLimit(transportBudget) ?: 200.0)
                viewModel.updateBudget(ExpenseCategories.SHOPPING, parseBudgetLimit(shoppingBudget) ?: 300.0)
                viewModel.updateBudget(ExpenseCategories.BILLS, parseBudgetLimit(billsBudget) ?: 250.0)
                viewModel.updateBudget(ExpenseCategories.ENTERTAINMENT, parseBudgetLimit(entertainmentBudget) ?: 150.0)
                viewModel.updateUserProfile(upiVpa, paypalHandle, "", "")
                viewModel.toggleBiometricLock(enableBiometrics)
            }
            viewModel.setOnboardingCompleted(true)

            prefs.edit()
                .putBoolean("has_completed_onboarding_$currentUserId", true)
                .putBoolean("has_completed_onboarding", true)
                .apply()
            if (saveProfile) UiMessage.show(setupDoneText)
            onSetupComplete()
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .padding(24.dp)
        ) {
            Spacer(modifier = Modifier.height(16.dp))

            // Header Indicator
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(modifier = Modifier.weight(1f, fill = false), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(28.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(text = "✨", style = SplitUpType.Caption)
                        }
                    }
                    Text(text = stringResource(R.string.onboarding_quick_setup), style = SplitUpType.RowTitle, color = MaterialTheme.colorScheme.onSurface)
                }
                TextButton(onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    completeOnboarding(saveProfile = false)
                }) {
                    Text(
                        text = stringResource(R.string.onboarding_skip),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = androidx.compose.ui.text.style.TextAlign.End,
                        maxLines = 2
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Main Setup Form
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .imePadding(),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = com.finance.splitup.ui.theme.AppLogoBlue,
                    modifier = Modifier.size(64.dp),
                    shadowElevation = 4.dp
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Rounded.AccountBalanceWallet,
                            contentDescription = null,
                            modifier = Modifier.size(32.dp),
                            tint = Color.White
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.onboarding_welcome),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = stringResource(R.string.onboarding_welcome_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // Currency Selection Card
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.onboarding_currency_title), style = SplitUpType.RowTitle)
                        ExposedDropdownMenuBox(
                            expanded = expandedCurrency,
                            onExpandedChange = { expandedCurrency = it }
                        ) {
                            OutlinedTextField(
                                value = selectedCurrency,
                                onValueChange = {},
                                readOnly = true,
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expandedCurrency) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, true),
                                shape = RoundedCornerShape(12.dp)
                            )
                            ExposedDropdownMenu(
                                expanded = expandedCurrency,
                                onDismissRequest = {
                                    expandedCurrency = false
                                    currencySearchQuery = ""
                                }
                            ) {
                                OutlinedTextField(
                                    value = currencySearchQuery,
                                    onValueChange = { currencySearchQuery = it },
                                    placeholder = { Text(stringResource(R.string.onboarding_search_currency)) },
                                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                                    modifier = Modifier.fillMaxWidth().padding(8.dp),
                                    singleLine = true,
                                    shape = RoundedCornerShape(8.dp)
                                )
                                val filteredCurrencies = Currencies.all.filter { it.contains(currencySearchQuery, ignoreCase = true) }
                                if (filteredCurrencies.isEmpty()) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.onboarding_no_currency), color = MaterialTheme.colorScheme.onSurfaceVariant) },
                                        onClick = {}
                                    )
                                } else {
                                    filteredCurrencies.forEach { currency ->
                                        DropdownMenuItem(
                                            text = {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    Text(Currencies.getFlag(currency), style = SplitUpType.BodyRegular)
                                                    Text(currency)
                                                }
                                            },
                                            onClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                selectedCurrency = currency
                                                expandedCurrency = false
                                                currencySearchQuery = ""
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Monthly Budgets Card
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(stringResource(R.string.onboarding_budgets_title), style = SplitUpType.RowTitle)
                        Text(
                            stringResource(R.string.onboarding_budgets_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = foodBudget,
                                onValueChange = { foodBudget = it.filter { c -> c.isDigit() } },
                                label = { Text(stringResource(R.string.onboarding_budget_food)) },
                                leadingIcon = { Text("🍔", style = SplitUpType.BodyRegular) },
                                prefix = { Text(currencySymbol) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp)
                            )
                            OutlinedTextField(
                                value = transportBudget,
                                onValueChange = { transportBudget = it.filter { c -> c.isDigit() } },
                                label = { Text(stringResource(R.string.onboarding_budget_transport)) },
                                leadingIcon = { Text("🚗", style = SplitUpType.BodyRegular) },
                                prefix = { Text(currencySymbol) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp)
                            )
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = shoppingBudget,
                                onValueChange = { shoppingBudget = it.filter { c -> c.isDigit() } },
                                label = { Text(stringResource(R.string.onboarding_budget_shopping)) },
                                leadingIcon = { Text("🛒", style = SplitUpType.BodyRegular) },
                                prefix = { Text(currencySymbol) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp)
                            )
                            OutlinedTextField(
                                value = billsBudget,
                                onValueChange = { billsBudget = it.filter { c -> c.isDigit() } },
                                label = { Text(stringResource(R.string.onboarding_budget_bills)) },
                                leadingIcon = { Text("⚡", style = SplitUpType.BodyRegular) },
                                prefix = { Text(currencySymbol) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp)
                            )
                        }
                        OutlinedTextField(
                            value = entertainmentBudget,
                            onValueChange = { entertainmentBudget = it.filter { c -> c.isDigit() } },
                                                            label = { Text(stringResource(R.string.onboarding_budget_entertainment)) },
                            leadingIcon = { Text("🎬", style = SplitUpType.BodyRegular) },
                            prefix = { Text(currencySymbol) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp)
                        )
                    }
                }

                // Payment Handles Card
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(stringResource(R.string.onboarding_handles_title), style = SplitUpType.RowTitle)
                        OutlinedTextField(
                            value = upiVpa,
                            onValueChange = { upiVpa = it },
                            label = { Text(stringResource(R.string.onboarding_upi)) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp)
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = paypalHandle,
                                onValueChange = { paypalHandle = it },
                                label = { Text(stringResource(R.string.onboarding_paypal)) },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp)
                            )
                            OutlinedButton(
                                onClick = { showPayPalLoginDialog = true },
                                modifier = Modifier.heightIn(min = 56.dp),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(stringResource(R.string.onboarding_connect), style = SplitUpType.ChipLabel)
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
                    }
                }

                // Security & Biometric Lock Card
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
                            Text(stringResource(R.string.onboarding_lock_title), style = SplitUpType.RowTitle)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                stringResource(R.string.onboarding_lock_body),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = enableBiometrics,
                            onCheckedChange = { checked ->
                                if (checked) {
                                    showPinDialog = true
                                    newPinInput = ""
                                } else {
                                    enableBiometrics = false
                                }
                            }
                        )
                    }
                }

                if (showPinDialog) {
                    AlertDialog(
                        onDismissRequest = { 
                            showPinDialog = false
                            newPinInput = ""
                            confirmPinInput = ""
                            pinError = null
                        },
                        title = { Text(stringResource(R.string.onboarding_pin_title), fontWeight = FontWeight.Bold) },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(stringResource(R.string.onboarding_pin_body), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                OutlinedTextField(
                                    value = newPinInput,
                                    onValueChange = { if (it.length <= 4 && it.all { c -> c.isDigit() }) newPinInput = it },
                                    label = { Text(stringResource(R.string.onboarding_pin_field)) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation()
                                )
                                OutlinedTextField(
                                    value = confirmPinInput,
                                    onValueChange = { if (it.length <= 4 && it.all { c -> c.isDigit() }) confirmPinInput = it },
                                    label = { Text(stringResource(R.string.onboarding_pin_confirm)) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation()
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
                                            pinError = pinTooEasy
                                        } else if (newPinInput == confirmPinInput) {
                                            val hashed = com.finance.splitup.data.PinSecurity.hash(newPinInput)
                                                ?: com.finance.splitup.data.PinSecurity.legacyHash(newPinInput)
                                            val sp = com.finance.splitup.data.EncryptedPrefs.getPreferences(context, "splitup_prefs")
                                            sp.edit().putString("security_pin_hash", hashed).apply()
                                            enableBiometrics = true
                                            showPinDialog = false
                                            newPinInput = ""
                                            confirmPinInput = ""
                                            pinError = null
                                            UiMessage.show(pinSaved)
                                        } else {
                                            pinError = pinMismatch
                                        }
                                    } else {
                                        pinError = pinLength
                                    }
                                }
                            ) {
                                Text(stringResource(R.string.onboarding_pin_set))
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { 
                                showPinDialog = false
                                newPinInput = ""
                                confirmPinInput = ""
                                pinError = null
                            }) {
                                Text(stringResource(R.string.onboarding_cancel))
                            }
                        }
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))
            }

            Spacer(modifier = Modifier.height(12.dp))

            Button(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    completeOnboarding()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 54.dp),
                shape = RoundedCornerShape(16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.onboarding_complete), style = SplitUpType.CardTitle)
                    Icon(Icons.Rounded.RocketLaunch, contentDescription = null, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}
