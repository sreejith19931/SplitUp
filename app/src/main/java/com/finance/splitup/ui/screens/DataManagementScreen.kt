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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.finance.splitup.R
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
    val userEmail = if (isGuest) "" else firebaseEmail.orEmpty()

    // Text read at composition, so a click handler or a local function can use
    // it and still follow a language change on the next recomposition.
    val shareBackupTitle = stringResource(R.string.data_share_backup_title)
    val backupExportFailed = stringResource(R.string.data_backup_export_failed)
    val restoreFailed = stringResource(R.string.data_restore_failed)
    val syncFailed = stringResource(R.string.data_sync_failed)
    val syncOk = stringResource(R.string.data_sync_ok)
    val syncPartial = stringResource(R.string.data_sync_partial)
    val syncCompleted = stringResource(R.string.data_sync_completed)
    val backupEmpty = stringResource(R.string.data_backup_empty)
    val pdfNotifTitle = stringResource(R.string.data_pdf_notification_title)
    val pdfNotifBody = stringResource(R.string.data_pdf_notification_body)
    val pdfFailed = stringResource(R.string.data_pdf_failed)
    val pdfFailedDetail = stringResource(R.string.data_pdf_failed_detail)
    val csvExported = stringResource(R.string.data_csv_exported)
    val csvExportFailed = stringResource(R.string.data_csv_export_failed)
    val csvUnreadable = stringResource(R.string.data_csv_unreadable)
    val csvNoRows = stringResource(R.string.data_csv_no_rows)
    val csvInvestments = stringResource(R.string.data_csv_imported_investments)
    val csvExpenses = stringResource(R.string.data_csv_imported_expenses)
    val csvImportFailed = stringResource(R.string.data_csv_import_failed)
    val allCleared = stringResource(R.string.data_all_cleared)
    val accountDeleted = stringResource(R.string.data_account_deleted)
    val deletingAccountText = stringResource(R.string.u1_deleting_account)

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
    var isDeletingAccount by remember { mutableStateOf(false) }

    // Google-only accounts have no SplitUp password: DeleteAccountGate asks
    // for a fresh Google sign-in instead, so the dialog must not show a
    // password field that can never succeed.
    val deleteNeedsPassword = remember(currentUser) {
        try {
            currentUser?.providerData?.any { it.providerId == "password" } ?: false
        } catch (_: Exception) {
            true
        }
    }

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
            context.startActivity(Intent.createChooser(intent, shareBackupTitle))
        } catch (e: Exception) {
            UiMessage.show(String.format(backupExportFailed, e.localizedMessage ?: ""))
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
                                UiMessage.show(message)
                            }
                        }
                    } else {
                        UiMessage.show(backupEmpty)
                    }
                } catch (e: Exception) {
                    UiMessage.show(String.format(restoreFailed, e.localizedMessage ?: ""))
                } finally {
                    isRestoringJson = false
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.data_title), fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.data_back)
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
                            Text(text = stringResource(R.string.data_sync_status), style = SplitUpType.RowTitle, maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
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
                                        UiMessage.show(if (hasUnsyncedChanges) syncPartial else syncOk)
                                    } catch (e: Exception) {
                                        UiMessage.show(String.format(syncFailed, e.localizedMessage ?: ""))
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
                                Text(stringResource(R.string.data_syncing), style = SplitUpType.Caption, maxLines = 1)
                            } else {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(stringResource(R.string.data_sync_now), style = SplitUpType.Caption, maxLines = 1)
                            }
                        }
                        }
                    }
                    Text(
                        text = when {
                            isGuest -> stringResource(R.string.data_saved_local)
                            hasUnsyncedChanges -> stringResource(R.string.data_unsynced)
                            else -> stringResource(R.string.data_all_synced)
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
                            text = stringResource(R.string.data_push_failures, pushFailureCount),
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
                            lastSync <= 0L -> stringResource(R.string.data_never_synced)
                            isStale -> stringResource(
                                R.string.data_last_sync_stale,
                                formatLastSyncTime(lastSync)
                            )
                            else -> stringResource(
                                R.string.data_last_sync,
                                formatLastSyncTime(lastSync)
                            )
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
                            Text(stringResource(R.string.data_reports_title), style = SplitUpType.CardTitle)
                            Text(stringResource(R.string.data_reports_sub), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                                        pdfNotifTitle,
                                        pdfNotifBody,
                                        FinanceViewModel.CHANNEL_EXPORTS_INSIGHTS
                                    )
                                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", pdfFile)
                                    val intent = Intent(Intent.ACTION_VIEW).apply {
                                        setDataAndType(uri, "application/pdf")
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(intent)
                                } else {
                                    UiMessage.show(pdfFailed)
                                }
                            } catch (e: Exception) {
                                UiMessage.show(String.format(pdfFailedDetail, e.localizedMessage ?: ""))
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.data_export_pdf))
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
                                UiMessage.show(csvExported)
                            } catch (e: Exception) {
                                UiMessage.show(String.format(csvExportFailed, e.localizedMessage ?: ""))
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.TableChart, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.data_export_csv))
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
                                    UiMessage.show(csvUnreadable)
                                } else {
                                    // Gap #20: an investments export round-trips too.
                                    val parsedInvestments = CsvExportImporter.parseInvestmentsFromCsv(text)
                                    if (parsedInvestments.isNotEmpty()) {
                                        viewModel.importInvestmentsFromCsv(parsedInvestments) { imported ->
                                            UiMessage.show(String.format(csvInvestments, imported))
                                        }
                                    } else {
                                        val parsed = CsvExportImporter.parseExpensesFromCsv(text)
                                        if (parsed.isEmpty()) {
                                            UiMessage.show(csvNoRows)
                                        } else {
                                            viewModel.importExpensesFromCsv(parsed) { imported ->
                                                UiMessage.show(String.format(csvExpenses, imported))
                                            }
                                        }
                                    }
                                }
                            } catch (e: Exception) {
                                UiMessage.show(String.format(csvImportFailed, e.localizedMessage ?: ""))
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
                        Text(stringResource(R.string.data_import_csv))
                    }

                    // Gap #37: a restore takes a moment; show that it runs.
                    if (isRestoringJson) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text(
                            stringResource(R.string.data_restoring),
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
                            Text(stringResource(R.string.data_backup_title), style = SplitUpType.BodySmallAlt)
                            Text(
                                stringResource(R.string.data_backup_sub),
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
                            Text(stringResource(R.string.data_restore_title), style = SplitUpType.BodySmallAlt)
                            Text(
                                stringResource(R.string.data_restore_sub),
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
                            Text(stringResource(R.string.data_danger_title), style = SplitUpType.CardTitle, color = MaterialTheme.colorScheme.error)
                            Text(stringResource(R.string.data_danger_sub), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                        Text(stringResource(R.string.data_clear_all), fontWeight = FontWeight.Bold)
                    }

                    if (isGuest) {
                        Text(
                            stringResource(R.string.u1_data_local_only_account),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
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
                        Text(stringResource(R.string.data_delete_account), fontWeight = FontWeight.Bold)
                    }
                    }
                }
            }
        }
    }

    // Dialogs
    if (showClearDataDialog) {
        AlertDialog(
            onDismissRequest = { showClearDataDialog = false },
            title = { Text(stringResource(R.string.data_clear_title), fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.data_clear_body))
                    Text(
                        stringResource(R.string.data_clear_tip),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (isCheckingUnsynced) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    } else if (hasUnsyncedChanges) {
                        Text(stringResource(R.string.data_clear_unsynced), color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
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
                                    UiMessage.show(syncCompleted)
                                } catch (e: Exception) {
                                    UiMessage.show(String.format(syncFailed, e.localizedMessage ?: ""))
                                }
                            }
                            viewModel.clearAllData()
                            UiMessage.show(allCleared)
                            showClearDataDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError)
                ) {
                    Text(stringResource(R.string.data_delete_all), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDataDialog = false }) {
                    Text(stringResource(R.string.data_cancel))
                }
            }
        )
    }

    if (showUnsettledDebtBlockDialog) {
        AlertDialog(
            onDismissRequest = { showUnsettledDebtBlockDialog = false },
            title = { Text(stringResource(R.string.data_debt_title), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(stringResource(R.string.data_debt_body), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                    Text(stringResource(R.string.data_bullet_list, debtGroupNames.joinToString("\n• ")))
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(stringResource(R.string.data_debt_hint))
                }
            },
            confirmButton = {
                Button(
                    onClick = { showUnsettledDebtBlockDialog = false },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary)
                ) {
                    Text(stringResource(R.string.data_understood), fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    if (showUnsettledWarningDialog) {
        AlertDialog(
            onDismissRequest = { showUnsettledWarningDialog = false },
            title = { Text(stringResource(R.string.data_unsettled_title), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(stringResource(R.string.data_unsettled_body), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                    Text(stringResource(R.string.data_bullet_list, unsettledGroupNames.joinToString("\n• ")))
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(stringResource(R.string.data_unsettled_hint))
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
                    Text(stringResource(R.string.data_proceed_delete), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showUnsettledWarningDialog = false }) {
                    Text(stringResource(R.string.data_cancel))
                }
            }
        )
    }

    if (showDeleteAccountDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteAccountDialog = false },
            title = { Text(stringResource(R.string.data_delete_title), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(stringResource(R.string.data_delete_warning), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                    Text(stringResource(R.string.data_delete_body, userEmail))
                    Text(stringResource(R.string.data_delete_cloud))
                    Text(stringResource(R.string.data_delete_groups))
                    Text(stringResource(R.string.data_delete_profile))
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(stringResource(R.string.data_delete_wipe))
                    Spacer(modifier = Modifier.height(4.dp))
                    if (deleteNeedsPassword) {
                        Text(stringResource(R.string.data_delete_password_hint))
                        OutlinedTextField(
                            value = deleteAccountPassword,
                            onValueChange = { deleteAccountPassword = it },
                            label = { Text(stringResource(R.string.data_account_password)) },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Text(stringResource(R.string.data_delete_google_hint))
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (isDeletingAccount) return@Button
                        isDeletingAccount = true
                        // Prove it is the account holder BEFORE any cloud
                        // ownership transfer or erase happens.
                        authViewModel.verifyAccountDeletion(
                            password = deleteAccountPassword,
                            onVerified = {
                                scope.launch {
                                    // Every group this account owns is transferred or
                                    // deleted first. A group that cannot be handled
                                    // stops the delete and names itself.
                                    val blocked = viewModel.prepareAccountDeletion()
                                    if (blocked.isNotEmpty()) {
                                        isDeletingAccount = false
                                        UiMessage.showLong(blocked.joinToString("\n"))
                                        return@launch
                                    }
                                    authViewModel.deleteAccount(
                                        password = deleteAccountPassword,
                                        alreadyVerified = true,
                                        onSuccess = {
                                            scope.launch {
                                                viewModel.clearAllData()
                                            }
                                            isDeletingAccount = false
                                            UiMessage.showLong(accountDeleted)
                                            showDeleteAccountDialog = false
                                        },
                                        onError = { errorMsg ->
                                            isDeletingAccount = false
                                            UiMessage.showLong(errorMsg)
                                        }
                                    )
                                }
                            },
                            onError = { errorMsg ->
                                isDeletingAccount = false
                                UiMessage.showLong(errorMsg)
                            }
                        )
                    },
                    enabled = !isDeletingAccount,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary)
                ) {
                    Text(if (isDeletingAccount) deletingAccountText else stringResource(R.string.data_delete_everything), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteAccountDialog = false }) {
                    Text(stringResource(R.string.data_cancel))
                }
            }
        )
    }

    if (showBackupPasswordDialog) {
        AlertDialog(
            onDismissRequest = { showBackupPasswordDialog = false },
            title = { Text(stringResource(R.string.data_backup_protect_title), fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        stringResource(R.string.data_backup_plain)
                    )
                    Text(stringResource(R.string.data_backup_min_length, com.finance.splitup.data.BackupCrypto.MIN_PASSWORD_LENGTH))
                    OutlinedTextField(
                        value = backupPassword,
                        onValueChange = { backupPassword = it },
                        label = { Text(stringResource(R.string.data_password)) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = backupPasswordConfirm,
                        onValueChange = { backupPasswordConfirm = it },
                        label = { Text(stringResource(R.string.data_repeat_password)) },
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
                    Text(stringResource(R.string.data_export_locked), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showBackupPasswordDialog = false
                        shareBackup(null)
                    }
                ) {
                    Text(stringResource(R.string.data_export_plain))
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
            title = { Text(stringResource(R.string.data_password_needed), fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.data_restore_locked))
                    OutlinedTextField(
                        value = restorePassword,
                        onValueChange = { restorePassword = it },
                        label = { Text(stringResource(R.string.data_password)) },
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
                            UiMessage.show(message)
                        }
                        protectedBackupText = null
                        restorePassword = ""
                    },
                    enabled = restorePassword.isNotEmpty()
                ) {
                    Text(stringResource(R.string.data_restore), fontWeight = FontWeight.Bold)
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
                    Text(stringResource(R.string.data_cancel))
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
                    message = stringResource(R.string.data_restoring_db)
                )
            }
        }
    }
}

// The date comes from the one app formatter; the clock time is a time, not a
// date, so the platform short time form follows the device language too.
private fun formatLastSyncTime(lastSync: Long): String {
    val date = java.time.Instant.ofEpochMilli(lastSync)
        .atZone(java.time.ZoneId.systemDefault())
        .toLocalDate()
    val time = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT)
        .format(java.util.Date(lastSync))
    return "${com.finance.splitup.data.LocaleFormats.mediumDate(date)}, $time"
}
