package com.finance.splitup.ui.screens

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.finance.splitup.data.CloudSyncManager
import com.finance.splitup.data.CsvExportImporter
import com.finance.splitup.data.PdfGenerator
import com.finance.splitup.viewmodel.AuthViewModel
import com.finance.splitup.viewmodel.FinanceViewModel
import kotlinx.coroutines.launch
import java.io.File
import com.finance.splitup.data.UiMessage
import com.finance.splitup.ui.theme.SplitUpType

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DataManagementScreen(
    viewModel: FinanceViewModel,
    authViewModel: AuthViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val expenses by viewModel.expenses.collectAsState()
    val groups by viewModel.groups.collectAsState()

    val currentUser = try {
        com.google.firebase.auth.FirebaseAuth.getInstance().currentUser
    } catch (_: Exception) {
        null
    }
    val authState by authViewModel.authState.collectAsState()
    // Finding 59: a guest has no cloud copy, so do not warn about sync.
    val isGuest = currentUser == null || authState is com.finance.splitup.viewmodel.AuthState.LocalDemo
    val firebaseEmail = currentUser?.email
    val userEmail = if (firebaseEmail.isNullOrBlank()) "user@splitupfin.vercel.app" else firebaseEmail

    var showDeleteAccountDialog by remember { mutableStateOf(false) }
    var showClearDataDialog by remember { mutableStateOf(false) }
    var showUnsettledWarningDialog by remember { mutableStateOf(false) }
    var showUnsettledDebtBlockDialog by remember { mutableStateOf(false) }
    var unsettledGroupNames by remember { mutableStateOf(listOf<String>()) }
    var debtGroupNames by remember { mutableStateOf(listOf<String>()) }
    var showTestingChecklistDialog by remember { mutableStateOf(false) }

    var hasUnsyncedChanges by remember { mutableStateOf(false) }
    var isCheckingUnsynced by remember { mutableStateOf(false) }
    var isSyncingNow by remember { mutableStateOf(false) }
    var isRestoringJson by remember { mutableStateOf(false) }
    // Pushes that did not reach the cloud. The row stays queued, so Sync Now
    // is the retry.
    var pushFailureCount by remember { mutableStateOf(0) }

    // A backup without a password is plain JSON, so the screen asks first and
    // says in plain words what the plain file holds.
    var showBackupPasswordDialog by remember { mutableStateOf(false) }
    var backupPassword by remember { mutableStateOf("") }
    var backupPasswordConfirm by remember { mutableStateOf("") }

    // A protected file asks for its password after it is read.
    var protectedBackupText by remember { mutableStateOf<String?>(null) }
    var showRestorePasswordDialog by remember { mutableStateOf(false) }
    var restorePassword by remember { mutableStateOf("") }

    // The password that proves the account holder before the cloud wipe.
    var deleteAccountPassword by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        isCheckingUnsynced = true
        hasUnsyncedChanges = viewModel.hasUnsyncedChanges()
        pushFailureCount = com.finance.splitup.data.PushFailures.count(context)
        isCheckingUnsynced = false
    }

    // A password typed for one delete must not stay in memory.
    LaunchedEffect(showDeleteAccountDialog) {
        if (showDeleteAccountDialog) deleteAccountPassword = ""
    }

    // Writes the backup file and hands it to a share target.
    fun shareBackup(password: String?) {
        try {
            val json = viewModel.exportBackupJson(password)
            val file = File(context.cacheDir, "splitup_backup_${System.currentTimeMillis()}.json")
            file.writeText(json)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/json"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Share Database Backup"))
        } catch (e: Exception) {
            UiMessage.show("Backup export failed: ${e.localizedMessage}")
        }
    }

    val restoreJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let {
            isRestoringJson = true
            scope.launch {
                try {
                    val inputStream = context.contentResolver.openInputStream(uri)
                    val jsonStr = inputStream?.bufferedReader()?.readText()
                    if (!jsonStr.isNullOrBlank()) {
                        if (com.finance.splitup.data.BackupCrypto.isEncrypted(jsonStr)) {
                            // A locked file needs its password before it is read.
                            isRestoringJson = false
                            restorePassword = ""
                            protectedBackupText = jsonStr
                            showRestorePasswordDialog = true
                        } else {
                            // Gap #17: the message comes from the import result, not
                            // from the tap. A broken or partial file now says so.
                            viewModel.importBackupJson(jsonStr) { ok, message ->
                                isRestoringJson = false
                                UiMessage.show(if (ok) "$message ✅" else message)
                            }
                        }
                    } else {
                        UiMessage.show("That backup file is empty.")
                    }
                } catch (e: Exception) {
                    UiMessage.show("Restore failed: ${e.localizedMessage}")
                } finally {
                    isRestoringJson = false
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Data & Backups", fontWeight = FontWeight.Bold) },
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
            // Cloud Sync Status Card
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.CloudSync, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text(text = "Cloud Sync Status", style = SplitUpType.RowTitle, maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        }
                        if (!isGuest) {
                        OutlinedButton(
                            onClick = {
                                isSyncingNow = true
                                scope.launch {
                                    try {
                                        val database = com.finance.splitup.data.db.AppDatabase.getDatabase(context)
                                        val repository = com.finance.splitup.data.repository.OfflineFirstFinanceRepository(database.financeDao())
                                        CloudSyncManager.performCloudSync(repository, context)
                                        // Re-read the dirty flags: forcing this to false hid
                                        // rows the push left behind, so the badge said
                                        // "synced" and the sign-out warning said otherwise.
                                        hasUnsyncedChanges = viewModel.hasUnsyncedChanges()
                                        pushFailureCount = com.finance.splitup.data.PushFailures.count(context)
                                        UiMessage.show(
                                            if (hasUnsyncedChanges) "Sync finished, but unsynced changes remain"
                                            else "Cloud sync completed successfully!"
                                        )
                                    } catch (e: Exception) {
                                        UiMessage.show("Sync failed: ${e.localizedMessage}")
                                    } finally {
                                        isSyncingNow = false
                                    }
                                }
                            },
                            enabled = !isSyncingNow,
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            if (isSyncingNow) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Syncing", style = SplitUpType.Caption, maxLines = 1)
                            } else {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Sync Now", style = SplitUpType.Caption, maxLines = 1)
                            }
                        }
                        }
                    }
                    Text(
                        text = when {
                            isGuest -> "Saved on this phone. Sign in to sync."
                            hasUnsyncedChanges -> "⚠️ Unsynced changes pending"
                            else -> "✨ All changes synced to cloud"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = when {
                            isGuest -> MaterialTheme.colorScheme.onSurfaceVariant
                            hasUnsyncedChanges -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.primary
                        },
                        fontSize = 12.sp
                    )
                    // A failed push is shown, never swallowed. Sync Now retries
                    // it, because the row is still queued.
                    if (!isGuest && pushFailureCount > 0) {
                        Text(
                            text = "$pushFailureCount record(s) not yet uploaded. Tap Sync Now to retry.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            fontSize = 12.sp
                        )
                    }
                    // Gap #23: stale data must not look the same as fresh data.
                    val lastSync = remember(isSyncingNow, hasUnsyncedChanges) {
                        val prefs = com.finance.splitup.data.EncryptedPrefs
                            .getPreferences(context, com.finance.splitup.data.SyncPrefs.FILE)
                        prefs.getLong("last_synced_at", 0L)
                    }
                    // Gap #24: say when the copy on this phone is old.
                    val lastSyncAge = if (lastSync > 0L) System.currentTimeMillis() - lastSync else 0L
                    val isStale = lastSyncAge > 24L * 60L * 60L * 1000L
                    if (!isGuest) {
                    Text(
                        text = when {
                            lastSync <= 0L -> "Never synced on this phone"
                            isStale -> formatLastSyncStale(lastSync)
                            else -> formatLastSync(lastSync)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isStale) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp
                    )
                    }
                }
            }
            // Data Exports & Backup Card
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
                        Icon(Icons.Rounded.Download, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Column {
                            Text("Data Reports & Backup", style = SplitUpType.CardTitle)
                            Text("Export PDF, CSV, or JSON database backups", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }

                    HorizontalDivider()

                    // PDF Report Button
                    OutlinedButton(
                        onClick = {
                            try {
                                val pdfFile = PdfGenerator.generateFullAppSummaryPdf(context, expenses, groups)
                                if (pdfFile != null) {
                                    viewModel.postSystemNotification(
                                        "App Summary PDF Exported 📄",
                                        "Your full summary report is ready.",
                                        FinanceViewModel.CHANNEL_EXPORTS_INSIGHTS
                                    )
                                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", pdfFile)
                                    val intent = Intent(Intent.ACTION_VIEW).apply {
                                        setDataAndType(uri, "application/pdf")
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(intent)
                                } else {
                                    UiMessage.show("Failed to generate PDF report")
                                }
                            } catch (e: Exception) {
                                UiMessage.show("PDF export failed: ${e.localizedMessage}")
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Export PDF Summary Report")
                    }

                    // CSV Export Button
                    OutlinedButton(
                        onClick = {
                            try {
                                val file = CsvExportImporter.exportExpensesToCsv(context, expenses)
                                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                                val intent = Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(uri, "text/csv")
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(intent)
                                UiMessage.show("CSV exported successfully!")
                            } catch (e: Exception) {
                                UiMessage.show("CSV Export failed: ${e.localizedMessage}")
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.TableChart, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Export CSV Transactions")
                    }

                    // CSV Import Button — mirrors the personal-expenses export:
                    // pick a file, parse it, bulk-insert. Each row becomes a new
                    // expense (fresh id), so re-importing the same file creates
                    // duplicates by design.
                    val csvImportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
                        if (uri != null) {
                            try {
                                val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                                if (text.isNullOrBlank()) {
                                    UiMessage.show("Could not read the selected file")
                                } else {
                                    // Gap #20: an investments export round-trips too.
                                    val parsedInvestments = CsvExportImporter.parseInvestmentsFromCsv(text)
                                    if (parsedInvestments.isNotEmpty()) {
                                        viewModel.importInvestmentsFromCsv(parsedInvestments) { imported ->
                                            UiMessage.show("Imported $imported investment(s) from CSV ✅")
                                        }
                                    } else {
                                        val parsed = CsvExportImporter.parseExpensesFromCsv(text)
                                        if (parsed.isEmpty()) {
                                            UiMessage.show("No expense or investment rows found in that file")
                                        } else {
                                            viewModel.importExpensesFromCsv(parsed) { imported ->
                                                UiMessage.show("Imported $imported expense(s) from CSV ✅")
                                            }
                                        }
                                    }
                                }
                            } catch (e: Exception) {
                                UiMessage.show("CSV import failed: ${e.localizedMessage}")
                            }
                        }
                    }
                    OutlinedButton(
                        onClick = { csvImportLauncher.launch("*/*") },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Import CSV Transactions")
                    }

                    // Gap #37: a restore takes a moment; show that it runs.
                    if (isRestoringJson) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text(
                            "Restoring backup…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    // Finding 60: plain names, a one-line description each, and
                    // opposite icons (download for backup, upload for restore).
                    OutlinedButton(
                        onClick = {
                            backupPassword = ""
                            backupPasswordConfirm = ""
                            showBackupPasswordDialog = true
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.Start) {
                            Text("Backup file", style = SplitUpType.BodySmallAlt)
                            Text(
                                "Save all data to one file",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = { restoreJsonLauncher.launch(arrayOf("application/json", "*/*")) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.Start) {
                            Text("Restore from file", style = SplitUpType.BodySmallAlt)
                            Text(
                                "Load data from a backup file",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Danger Zone Card
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.2f)),
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Rounded.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                        Column {
                            Text("Danger Zone", style = SplitUpType.CardTitle, color = MaterialTheme.colorScheme.error)
                            Text("Permanently erase records or reset app data", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.error.copy(alpha = 0.3f))

                    Button(
                        onClick = { showClearDataDialog = true },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.3f),
                            contentColor = MaterialTheme.colorScheme.error
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                        elevation = ButtonDefaults.buttonElevation(0.dp)
                    ) {
                        Icon(Icons.Rounded.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Clear All App Data", fontWeight = FontWeight.Bold)
                    }

                    Button(
                        onClick = {
                            val settlementsUseCase = com.finance.splitup.domain.CalculateGroupSettlementsUseCase()
                            val currentUserName = viewModel.currentUserName
                            val currentUserEmail = viewModel.currentUserEmail
                            val defaultCurrency = viewModel.defaultCurrency

                            val groupsWhereUserOwes = groups.filter { group ->
                                val settlements = settlementsUseCase.calculateSettlements(group, defaultCurrency, currentUserName, currentUserEmail)
                                settlements.any { s ->
                                    s.from.equals("You", ignoreCase = true) ||
                                    s.from.equals(currentUserName, ignoreCase = true) ||
                                    (!currentUserEmail.isBlank() && s.from.equals(currentUserEmail, ignoreCase = true))
                                }
                            }.map { it.name }

                            if (groupsWhereUserOwes.isNotEmpty()) {
                                debtGroupNames = groupsWhereUserOwes
                                showUnsettledDebtBlockDialog = true
                            } else {
                                val unsettled = groups.filter { group ->
                                    val settlements = settlementsUseCase.calculateSettlements(group, defaultCurrency, currentUserName, currentUserEmail)
                                    settlements.isNotEmpty()
                                }.map { it.name }

                                if (unsettled.isNotEmpty()) {
                                    unsettledGroupNames = unsettled
                                    showUnsettledWarningDialog = true
                                } else {
                                    showDeleteAccountDialog = true
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.3f),
                            contentColor = MaterialTheme.colorScheme.error
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                        elevation = ButtonDefaults.buttonElevation(0.dp)
                    ) {
                        Icon(Icons.Rounded.PersonRemove, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Delete Account", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    // Dialogs
    if (showClearDataDialog) {
        AlertDialog(
            onDismissRequest = { showClearDataDialog = false },
            title = { Text("Clear All Data?", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("This will permanently delete all your personal expenses, groups, and settlements. This action cannot be undone.")
                    Text(
                        "Tip: use Backup file first if you want a copy.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (isCheckingUnsynced) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    } else if (hasUnsyncedChanges) {
                        Text("⚠️ Warning: You have unsynced offline changes. Clearing data will permanently discard these changes.", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            if (hasUnsyncedChanges) {
                                try {
                                    val database = com.finance.splitup.data.db.AppDatabase.getDatabase(context)
                                    val repository = com.finance.splitup.data.repository.OfflineFirstFinanceRepository(database.financeDao())
                                    CloudSyncManager.performCloudSync(repository, context)
                                    UiMessage.show("Sync completed successfully!")
                                } catch (e: Exception) {
                                    UiMessage.show("Sync failed: ${e.localizedMessage}")
                                }
                            }
                            viewModel.clearAllData()
                            UiMessage.show("All app data cleared.")
                            showClearDataDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError)
                ) {
                    Text("Delete all data", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDataDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showUnsettledDebtBlockDialog) {
        AlertDialog(
            onDismissRequest = { showUnsettledDebtBlockDialog = false },
            title = { Text("Account Deletion Blocked", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("⚠️ You cannot delete your account because you owe money in the following group(s):", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                    Text("• ${debtGroupNames.joinToString("\n• ")}")
                    Spacer(modifier = Modifier.height(4.dp))
                    Text("Please settle your balances with other members in these groups before attempting to delete your account.")
                }
            },
            confirmButton = {
                Button(
                    onClick = { showUnsettledDebtBlockDialog = false },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary)
                ) {
                    Text("Understood", fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    if (showUnsettledWarningDialog) {
        AlertDialog(
            onDismissRequest = { showUnsettledWarningDialog = false },
            title = { Text("Unsettled Groups Exist", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("⚠️ You have active unsettled balances in the following groups:", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                    Text("• ${unsettledGroupNames.joinToString("\n• ")}")
                    Spacer(modifier = Modifier.height(4.dp))
                    Text("Deleting your account will leave these debts unsettled with other members. Do you still want to proceed?")
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showUnsettledWarningDialog = false
                        showDeleteAccountDialog = true
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError)
                ) {
                    Text("Proceed to Delete", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showUnsettledWarningDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showDeleteAccountDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteAccountDialog = false },
            title = { Text("Delete Account Permanently?", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("⚠️ WARNING: This action cannot be undone!", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                    Text("Deleting your account ($userEmail) will permanently remove:")
                    Text("• All cloud backups and synced expenses")
                    Text("• All groups, budgets, incomes, and recurring expenses")
                    Text("• Your profile and authentication credentials")
                    Spacer(modifier = Modifier.height(4.dp))
                    Text("All data will be completely wiped from the cloud and device.")
                    Spacer(modifier = Modifier.height(4.dp))
                    Text("Type your account password to confirm it is you. Nothing is deleted before the password is correct.")
                    OutlinedTextField(
                        value = deleteAccountPassword,
                        onValueChange = { deleteAccountPassword = it },
                        label = { Text("Account password") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            // Every group this account owns is transferred or
                            // deleted first. A group that cannot be handled
                            // stops the delete and names itself.
                            val blocked = viewModel.prepareAccountDeletion()
                            if (blocked.isNotEmpty()) {
                                UiMessage.showLong(blocked.joinToString("\n"))
                                return@launch
                            }
                            authViewModel.deleteAccount(
                                password = deleteAccountPassword,
                                onSuccess = {
                                    scope.launch {
                                        viewModel.clearAllData()
                                    }
                                    UiMessage.showLong("Account and all data deleted successfully.")
                                    showDeleteAccountDialog = false
                                },
                                onError = { errorMsg ->
                                    UiMessage.showLong(errorMsg)
                                }
                            )
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary)
                ) {
                    Text("Delete Everything", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteAccountDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showBackupPasswordDialog) {
        AlertDialog(
            onDismissRequest = { showBackupPasswordDialog = false },
            title = { Text("Protect the backup file", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "A backup file without a password holds your names, email addresses and every amount in plain text. Anyone who gets the file can read all of it."
                    )
                    Text("A password of at least ${com.finance.splitup.data.BackupCrypto.MIN_PASSWORD_LENGTH} characters locks the file. Keep it safe: a locked backup cannot be opened without it.")
                    OutlinedTextField(
                        value = backupPassword,
                        onValueChange = { backupPassword = it },
                        label = { Text("Password") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = backupPasswordConfirm,
                        onValueChange = { backupPasswordConfirm = it },
                        label = { Text("Repeat password") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showBackupPasswordDialog = false
                        shareBackup(backupPassword)
                    },
                    enabled = backupPassword.length >= com.finance.splitup.data.BackupCrypto.MIN_PASSWORD_LENGTH &&
                        backupPassword == backupPasswordConfirm
                ) {
                    Text("Export locked", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showBackupPasswordDialog = false
                        shareBackup(null)
                    }
                ) {
                    Text("Export without password")
                }
            }
        )
    }

    if (showRestorePasswordDialog && protectedBackupText != null) {
        AlertDialog(
            onDismissRequest = {
                showRestorePasswordDialog = false
                protectedBackupText = null
            },
            title = { Text("Password needed", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("This backup file is locked. Enter the password that was used to make it.")
                    OutlinedTextField(
                        value = restorePassword,
                        onValueChange = { restorePassword = it },
                        label = { Text("Password") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val text = protectedBackupText ?: return@Button
                        showRestorePasswordDialog = false
                        isRestoringJson = true
                        viewModel.importBackupJson(text, restorePassword) { ok, message ->
                            isRestoringJson = false
                            UiMessage.show(if (ok) "$message ✅" else message)
                        }
                        protectedBackupText = null
                        restorePassword = ""
                    },
                    enabled = restorePassword.isNotEmpty()
                ) {
                    Text("Restore", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showRestorePasswordDialog = false
                        protectedBackupText = null
                        restorePassword = ""
                    }
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    if (isRestoringJson) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.85f)),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 8.dp,
                modifier = Modifier.size(240.dp)
            ) {
                com.finance.splitup.ui.components.SplitUpLoadingAnimation(
                    message = "Restoring Database..."
                )
            }
        }
    }
}

// Non-composable formatters: reading Locale.getDefault() inside a composable
// body is a lint error (NonObservableLocale); the read must live outside
// recomposition, so the formatting happens in plain functions.
private fun formatLastSync(lastSync: Long): String =
    "Last sync: " + java.text.SimpleDateFormat("d MMM, HH:mm", java.util.Locale.getDefault())
        .format(java.util.Date(lastSync))

private fun formatLastSyncStale(lastSync: Long): String =
    formatLastSync(lastSync) + " · more than a day old. Tap Sync Now."
