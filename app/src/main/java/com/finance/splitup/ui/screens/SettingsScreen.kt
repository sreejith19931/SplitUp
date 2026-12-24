package com.finance.splitup.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ExitToApp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.finance.splitup.ui.components.tourTarget
import com.finance.splitup.ui.components.TourHighlightArea
import com.finance.splitup.BuildConfig
import com.finance.splitup.R
import com.finance.splitup.data.Currencies
import com.finance.splitup.ui.theme.ThemeMode
import com.finance.splitup.viewmodel.AuthViewModel
import com.finance.splitup.viewmodel.FinanceViewModel
import kotlinx.coroutines.launch
import java.util.Locale
import com.finance.splitup.data.UiMessage
import com.finance.splitup.ui.theme.SplitUpType

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: FinanceViewModel,
    authViewModel: AuthViewModel = androidx.lifecycle.viewmodel.compose.viewModel(),
    onNavigateToEditProfile: () -> Unit = {},
    onNavigateToSubscriptions: () -> Unit = {},
    onNavigateToInsights: () -> Unit = {},
    onNavigateToAbout: () -> Unit = {},
    onNavigateToSecurity: () -> Unit = {},
    onNavigateToDataManagement: () -> Unit = {},
    onNavigateToBugReport: () -> Unit = {},
    onNavigateToDashboard: () -> Unit = {},
    onSignIn: () -> Unit = {}
) {
    val context = LocalContext.current
    val authState by authViewModel.authState.collectAsState()
    val currentUser = try {
        com.google.firebase.auth.FirebaseAuth.getInstance().currentUser
    } catch (_: Exception) {
        null
    }
    val isGuest = currentUser == null || authState is com.finance.splitup.viewmodel.AuthState.LocalDemo
    val firebaseEmail = currentUser?.email
    val userEmail = if (isGuest || firebaseEmail.isNullOrBlank()) "" else firebaseEmail
    val guestName = stringResource(R.string.settings_guest_name)
    val defaultUserName = stringResource(R.string.settings_default_user_name)
    val userName = if (isGuest) {
        guestName
    } else {
        currentUser?.displayName?.takeIf { it.isNotBlank() } ?: firebaseEmail?.substringBefore("@").orEmpty().ifBlank { defaultUserName }
    }
    val userInitials = remember(userName) { getInitials(userName) }

    var showSignOutDialog by remember { mutableStateOf(false) }
    var showExitGuestDialog by remember { mutableStateOf(false) }
    var showProfileQrDialog by remember { mutableStateOf(false) }
    var hasUnsyncedChanges by remember { mutableStateOf(false) }
    var isCheckingUnsynced by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(showSignOutDialog) {
        if (showSignOutDialog) {
            isCheckingUnsynced = true
            hasUnsyncedChanges = viewModel.hasUnsyncedChanges()
            isCheckingUnsynced = false
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title), style = SplitUpType.ScreenSubtitle) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 10.dp, vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                item {
                    // User Profile Card
                    Card(
                        modifier = Modifier
                            .fillMaxWidth(),
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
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
                            Spacer(modifier = Modifier.width(16.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(text = userName, style = SplitUpType.SectionTitle, color = MaterialTheme.colorScheme.onPrimaryContainer, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                Text(
                                    text = if (isGuest) stringResource(R.string.settings_data_stays_on_phone) else userEmail,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                if (isGuest) {
                                    Button(
                                        onClick = onSignIn,
                                        modifier = Modifier.fillMaxWidth(),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(Icons.Rounded.Login, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Text(text = stringResource(R.string.settings_sign_in), style = SplitUpType.ChipLabel, maxLines = 1)
                                        }
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                    if (!isGuest) Button(
                                        onClick = onNavigateToEditProfile,
                                        enabled = true,
                                        modifier = Modifier.weight(1f),
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(14.dp))
                                            Text(text = stringResource(R.string.settings_edit_profile), style = SplitUpType.Caption, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                        }
                                    }
                                    if (!isGuest) Button(
                                        onClick = { showProfileQrDialog = true },
                                        modifier = Modifier.weight(1f),
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                                        shape = RoundedCornerShape(10.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MaterialTheme.colorScheme.secondary,
                                            contentColor = MaterialTheme.colorScheme.primary
                                        )
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(Icons.Rounded.QrCode, contentDescription = null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                                            Text(text = stringResource(R.string.settings_my_qr_code), style = SplitUpType.ChipLabel, color = MaterialTheme.colorScheme.primary, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    // Preferences & General Card
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .tourTarget(TourHighlightArea.SETTINGS_PREFERENCES),
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(stringResource(R.string.settings_preferences_title), style = SplitUpType.CardTitle, color = MaterialTheme.colorScheme.primary)

                            // Currency Selector
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.CurrencyExchange, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Text(stringResource(R.string.settings_default_currency), style = SplitUpType.ItemTitleMedium)
                                }
                                var expandedCurrencyDropdown by remember { mutableStateOf(false) }
                                Box {
                                    OutlinedButton(
                                        onClick = { expandedCurrencyDropdown = true },
                                        shape = RoundedCornerShape(12.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                                    ) {
                                        Text(
                                            text = "${Currencies.getFlag(viewModel.defaultCurrency)} ${viewModel.defaultCurrency}",
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 2,
                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = expandedCurrencyDropdown,
                                        onDismissRequest = { expandedCurrencyDropdown = false }
                                    ) {
                                        Currencies.all.forEach { currency ->
                                            DropdownMenuItem(
                                                text = { Text("${Currencies.getFlag(currency)} $currency") },
                                                onClick = {
                                                    viewModel.updateDefaultCurrency(currency)
                                                    expandedCurrencyDropdown = false
                                                }
                                            )
                                        }
                                    }
                                }
                            }

                            // Live Exchange Rates Sync Info & Refresh Button
                            val lastUpdated by com.finance.splitup.data.CurrencyApiService.lastUpdatedTime.collectAsState()
                            val ratesTodayLabel = stringResource(R.string.settings_rates_today)
                            val formattedTime = remember(lastUpdated, ratesTodayLabel) {
                                val date = java.util.Date(lastUpdated)
                                val now = java.util.Calendar.getInstance()
                                val then = java.util.Calendar.getInstance().apply { time = date }
                                val sameDay = now.get(java.util.Calendar.YEAR) == then.get(java.util.Calendar.YEAR) &&
                                    now.get(java.util.Calendar.DAY_OF_YEAR) == then.get(java.util.Calendar.DAY_OF_YEAR)
                                val time = java.text.SimpleDateFormat("HH:mm", Locale.getDefault()).format(date)
                                if (sameDay) String.format(Locale.getDefault(), ratesTodayLabel, time)
                                else java.text.SimpleDateFormat("d MMM, HH:mm", Locale.getDefault()).format(date)
                            }
                            var isRefreshingRates by remember { mutableStateOf(false) }

                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(text = stringResource(R.string.settings_live_rates), style = SplitUpType.ItemTitleMedium, modifier = Modifier.weight(1f), maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                    // Read at composition, so a language change updates them.
                                    val ratesUpdatedText = stringResource(R.string.settings_rates_updated)
                                    val ratesFailedText = stringResource(R.string.settings_rates_failed)
                                    OutlinedButton(
                                        onClick = {
                                            isRefreshingRates = true
                                            scope.launch {
                                                try {
                                                    com.finance.splitup.data.CurrencyApiService.updateLiveRates()
                                                    UiMessage.show(ratesUpdatedText)
                                                } catch (_: Exception) {
                                                    UiMessage.show(ratesFailedText)
                                                } finally {
                                                    isRefreshingRates = false
                                                }
                                            }
                                        },
                                        enabled = !isRefreshingRates,
                                        shape = RoundedCornerShape(12.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                                    ) {
                                        if (isRefreshingRates) {
                                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(stringResource(R.string.settings_updating), style = SplitUpType.Caption, maxLines = 1)
                                        } else {
                                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(stringResource(R.string.settings_refresh), style = SplitUpType.Caption, maxLines = 1)
                                        }
                                    }
                                }
                                Text(stringResource(R.string.settings_last_synced, formattedTime), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }

                            // Common Currency Rates display
                            Spacer(modifier = Modifier.height(2.dp))
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    val baseCurrency = viewModel.defaultCurrency
                                    val baseCode = baseCurrency.substringBefore(" ").ifBlank { "EUR" }
                                    Text(stringResource(R.string.settings_common_rates, baseCode), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                    // Show every supported currency except the base —
                                    // a hardcoded list left EUR invisible whenever the
                                    // user switched their default off EUR.
                                    val ratesList = Currencies.all
                                        .map { it.substringBefore(" ") }
                                        .filter { it != baseCode }
                                        .map { code -> code to Currencies.convert(1.0, baseCurrency, code) }
                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        ratesList.forEach { (curr, rate) ->
                                            Box(modifier = Modifier.widthIn(min = 76.dp)) {
                                                Text(text = "${Currencies.getFlag(curr)} $curr: ${com.finance.splitup.data.LocaleFormats.fixed2(rate)}", style = SplitUpType.BodySmallAlt, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        }
                                    }
                                }
                            }

                            // Theme Selector
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Icon(Icons.Rounded.Palette, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Text(stringResource(R.string.settings_app_theme), style = SplitUpType.ItemTitleMedium)
                                }
                                SingleChoiceSegmentedButtonRow(
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    SegmentedButton(
                                        selected = viewModel.themeMode == ThemeMode.SYSTEM,
                                        onClick = { viewModel.updateThemeMode(ThemeMode.SYSTEM) },
                                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 3),
                                        icon = {},
                                        modifier = Modifier.weight(1f),
                                        colors = SegmentedButtonDefaults.colors(
                                            activeContainerColor = MaterialTheme.colorScheme.primary,
                                            activeContentColor = MaterialTheme.colorScheme.onPrimary,
                                            inactiveContainerColor = MaterialTheme.colorScheme.surface,
                                            inactiveContentColor = MaterialTheme.colorScheme.onSurface
                                        )
                                    ) { Text(stringResource(R.string.settings_theme_system), style = SplitUpType.Caption, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }
                                    SegmentedButton(
                                        selected = viewModel.themeMode == ThemeMode.LIGHT,
                                        onClick = { viewModel.updateThemeMode(ThemeMode.LIGHT) },
                                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 3),
                                        icon = {},
                                        modifier = Modifier.weight(1f),
                                        colors = SegmentedButtonDefaults.colors(
                                            activeContainerColor = MaterialTheme.colorScheme.primary,
                                            activeContentColor = MaterialTheme.colorScheme.onPrimary,
                                            inactiveContainerColor = MaterialTheme.colorScheme.surface,
                                            inactiveContentColor = MaterialTheme.colorScheme.onSurface
                                        )
                                    ) { Text(stringResource(R.string.settings_theme_light), style = SplitUpType.Caption, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }
                                    SegmentedButton(
                                        selected = viewModel.themeMode == ThemeMode.DARK,
                                        onClick = { viewModel.updateThemeMode(ThemeMode.DARK) },
                                        shape = SegmentedButtonDefaults.itemShape(index = 2, count = 3),
                                        icon = {},
                                        modifier = Modifier.weight(1f),
                                        colors = SegmentedButtonDefaults.colors(
                                            activeContainerColor = MaterialTheme.colorScheme.primary,
                                            activeContentColor = MaterialTheme.colorScheme.onPrimary,
                                            inactiveContainerColor = MaterialTheme.colorScheme.surface,
                                            inactiveContentColor = MaterialTheme.colorScheme.onSurface
                                        )
                                    ) { Text(stringResource(R.string.settings_theme_dark), style = SplitUpType.Caption, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }
                                }
                            }

                            HorizontalDivider()

                            // Subscriptions Row
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(onClick = onNavigateToSubscriptions)
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Icon(Icons.Rounded.Subscriptions, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Column {
                                        Text(stringResource(R.string.settings_subscriptions_title), style = SplitUpType.ItemTitleMedium)
                                        Text(stringResource(R.string.settings_subscriptions_subtitle), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.outline)
                            }

                            // Insights Row
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(onClick = onNavigateToInsights)
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Icon(Icons.Rounded.Insights, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Column {
                                        Text(stringResource(R.string.settings_insights_title), style = SplitUpType.ItemTitleMedium)
                                        Text(stringResource(R.string.settings_insights_subtitle), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.outline)
                            }
                        }
                    }
                }

                item {
                    // Security & Protection Card
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onNavigateToSecurity),
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.Security, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Column {
                                    Text(stringResource(R.string.settings_security_title), style = SplitUpType.RowTitle)
                                    Text(stringResource(R.string.settings_security_subtitle), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }

                item {
                    // Data Management & Backups Card
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onNavigateToDataManagement),
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.Storage, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Column {
                                    Text(stringResource(R.string.settings_data_title), style = SplitUpType.RowTitle)
                                    Text(stringResource(R.string.settings_data_subtitle), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }

                item {
                    // About Card
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onNavigateToAbout),
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Icon(Icons.Rounded.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Text(stringResource(R.string.settings_about_title), style = SplitUpType.RowTitle)
                            }
                            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }

                item {
                    // Bug report: reads the app log, removes private data, and lets
                    // the user share it or open the web form.
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onNavigateToBugReport),
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.BugReport, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Column {
                                    Text(stringResource(R.string.settings_bug_title), style = SplitUpType.RowTitle)
                                    Text(stringResource(R.string.settings_bug_subtitle), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }

                item {
                    // Sign out, or leave guest mode without deleting local data
                    OutlinedButton(
                        onClick = { if (isGuest) showExitGuestDialog = true else showSignOutDialog = true },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ExitToApp, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (isGuest) stringResource(R.string.settings_exit_guest) else stringResource(R.string.settings_sign_out), fontWeight = FontWeight.Bold)
                    }
                }

                item {
                    val versionName = com.finance.splitup.BuildConfig.VERSION_NAME
                    val versionCode = com.finance.splitup.BuildConfig.VERSION_CODE
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                        ) {
                            Text(
                                text = stringResource(R.string.settings_version, versionName, versionCode),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }



            if (showExitGuestDialog) {
                AlertDialog(
                    onDismissRequest = { showExitGuestDialog = false },
                    title = { Text(stringResource(R.string.settings_exit_guest_title), fontWeight = FontWeight.Bold) },
                    text = { Text(stringResource(R.string.settings_exit_guest_body)) },
                    confirmButton = {
                        Button(
                            onClick = {
                                showExitGuestDialog = false
                                onSignIn()
                            }
                        ) {
                            Text(stringResource(R.string.settings_exit_guest))
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showExitGuestDialog = false }) {
                            Text(stringResource(R.string.settings_cancel))
                        }
                    }
                )
            }

            if (!isGuest && showSignOutDialog) {
                val signOutBlockedText = stringResource(R.string.settings_sign_out_unsynced_blocked)
                val syncFailedRetryText = stringResource(R.string.settings_sync_failed_retry)
                AlertDialog(
                    onDismissRequest = { showSignOutDialog = false },
                    title = { Text(stringResource(R.string.settings_sign_out), fontWeight = FontWeight.Bold) },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(stringResource(R.string.settings_sign_out_confirm))
                            if (isCheckingUnsynced) {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            } else if (hasUnsyncedChanges) {
                                Text(stringResource(R.string.settings_unsynced_warning), color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    },
                    confirmButton = {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (hasUnsyncedChanges) {
                                // Read at composition, so a language change updates them.
                                val syncCompleteText = stringResource(R.string.settings_sync_complete)
                                val syncFailedFormat = stringResource(R.string.settings_sync_failed)
                                Button(
                                    onClick = {
                                        scope.launch {
                                            try {
                                                val database = com.finance.splitup.data.db.AppDatabase.getDatabase(context)
                                                val repository = com.finance.splitup.data.repository.OfflineFirstFinanceRepository(database.financeDao())
                                                val synced = com.finance.splitup.data.CloudSyncManager.performCloudSync(repository, context)
                                                if (synced) {
                                                    UiMessage.show(syncCompleteText)
                                                    hasUnsyncedChanges = false
                                                } else {
                                                    UiMessage.show(syncFailedRetryText)
                                                }
                                            } catch (e: Exception) {
                                                UiMessage.show(String.format(syncFailedFormat, e.localizedMessage ?: ""))
                                            }
                                        }
                                    }
                                ) {
                                    Text(stringResource(R.string.settings_sync_now))
                                }
                            }
                            Button(
                                onClick = {
                                    authViewModel.signOut(
                                        onSyncFailed = { UiMessage.showLong(signOutBlockedText) },
                                        onComplete = { showSignOutDialog = false }
                                    )
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary)
                            ) {
                                Text(stringResource(R.string.settings_sign_out))
                            }
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showSignOutDialog = false }) {
                            Text(stringResource(R.string.settings_cancel))
                        }
                    }
                )
            }

            if (showProfileQrDialog) {
                ProfileQRCodeDialog(
                    name = userName,
                    email = userEmail,
                    onDismiss = { showProfileQrDialog = false }
                )
            }
        }
    }
}
}
