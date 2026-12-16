package com.finance.splitup.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.finance.splitup.BuildConfig
import com.finance.splitup.R
import com.finance.splitup.data.AppLog
import com.finance.splitup.data.BugReport
import com.finance.splitup.data.UiMessage
import com.finance.splitup.ui.theme.SplitUpType
import com.finance.splitup.viewmodel.FinanceViewModel
import java.io.File

/**
 * Settings -> Report a bug.
 *
 * Reads the app log, removes private data, and shows an editable report. The app
 * sends nothing: Share hands the text and the log file to the system share sheet,
 * and "Open the report page" opens the web form.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BugReportScreen(
    viewModel: FinanceViewModel,
    onBack: () -> Unit = {}
) {
    val context = LocalContext.current
    val groups by viewModel.groups.collectAsState()

    val versionLine = remember {
        "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
    }
    val deviceLine = remember {
        "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
    }
    // A crash that closed the app leaves a file behind; it is the best log then.
    val crashText = remember { AppLog.readCrashFile(context) }
    val logLabel = if (crashText != null) {
        stringResource(R.string.bug_report_log_label_crash)
    } else {
        stringResource(R.string.bug_report_log_label_tail, AppLog.MAX_LINES)
    }
    val rawLog = remember(crashText) { crashText ?: AppLog.tailText() }

    val memberNames = remember(groups) {
        val selfName = try {
            com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.displayName.orEmpty()
        } catch (_: Exception) {
            ""
        }
        (groups.flatMap { group ->
            group.members + group.pendingMembers + group.memberAccounts.map { it.name }
        } + selfName).filter { it.isNotBlank() }.distinct()
    }
    val groupNames = remember(groups) {
        groups.map { it.name }.filter { it.isNotBlank() }.distinct()
    }
    val redacted = remember(rawLog, memberNames, groupNames) {
        // Serial numbers are removed by their label ("serial=", "android_id="),
        // so the app needs no phone-state permission for this.
        BugReport.redact(
            input = rawLog,
            memberNames = memberNames,
            groupNames = groupNames
        )
    }

    var whatHappened by rememberSaveable { mutableStateOf("") }
    var whatExpected by rememberSaveable { mutableStateOf("") }
    var steps by rememberSaveable { mutableStateOf("") }
    var preview by remember { mutableStateOf("") }
    // Once the user edits the preview, new keystrokes in the fields must not
    // overwrite that edit.
    var previewEdited by remember { mutableStateOf(false) }

    LaunchedEffect(whatHappened, whatExpected, steps, previewEdited) {
        if (!previewEdited) {
            preview = BugReport.build(
                whatHappened = whatHappened,
                whatExpected = whatExpected,
                steps = steps,
                appVersion = versionLine,
                device = deviceLine,
                logText = redacted.text,
                logLabel = logLabel
            )
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.bug_report_title), style = SplitUpType.ScreenSubtitle) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.bug_report_back))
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
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                stringResource(R.string.bug_report_intro),
                style = MaterialTheme.typography.bodyMedium
            )

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.bug_report_removed_title), style = SplitUpType.RowTitle)
                    Text(redacted.summary, style = MaterialTheme.typography.bodySmall)
                }
            }

            OutlinedTextField(
                value = whatHappened,
                onValueChange = { whatHappened = it },
                label = { Text(stringResource(R.string.bug_report_field_happened)) },
                modifier = Modifier.fillMaxWidth(),
                minLines = 3,
                shape = RoundedCornerShape(12.dp)
            )
            OutlinedTextField(
                value = whatExpected,
                onValueChange = { whatExpected = it },
                label = { Text(stringResource(R.string.bug_report_field_expected)) },
                modifier = Modifier.fillMaxWidth(),
                minLines = 3,
                shape = RoundedCornerShape(12.dp)
            )
            OutlinedTextField(
                value = steps,
                onValueChange = { steps = it },
                label = { Text(stringResource(R.string.bug_report_field_steps)) },
                modifier = Modifier.fillMaxWidth(),
                minLines = 4,
                shape = RoundedCornerShape(12.dp)
            )

            ReportFact(stringResource(R.string.bug_report_fact_version), versionLine)
            ReportFact(stringResource(R.string.bug_report_fact_device), deviceLine)
            ReportFact(
                stringResource(R.string.bug_report_fact_log),
                if (crashText != null) {
                    stringResource(R.string.bug_report_log_crash)
                } else {
                    stringResource(R.string.bug_report_log_tail, AppLog.MAX_LINES)
                }
            )

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.bug_report_preview_title), style = SplitUpType.RowTitle)
                OutlinedTextField(
                    value = preview,
                    onValueChange = {
                        preview = it
                        previewEdited = true
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(320.dp),
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                    shape = RoundedCornerShape(12.dp)
                )
            }

            // Read before the handlers: stringResource cannot run inside a click.
            val shareSubject = stringResource(R.string.bug_report_share_subject, versionLine)
            val shareChooser = stringResource(R.string.bug_report_share_chooser)
            val shareFailedText = stringResource(R.string.bug_report_share_failed)
            val noBrowserText = stringResource(R.string.bug_report_no_browser)

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = {
                        try {
                            val dir = File(context.cacheDir, "bug_report").apply { mkdirs() }
                            val logFile = File(dir, "splitup-log.txt")
                            // The edited preview is what the user approved: attach
                            // it, not the unedited redacted log.
                            logFile.writeText(preview.ifBlank { redacted.text })
                            val uri = FileProvider.getUriForFile(
                                context,
                                "${context.packageName}.fileprovider",
                                logFile
                            )
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, shareSubject)
                                putExtra(Intent.EXTRA_TEXT, preview)
                                putExtra(Intent.EXTRA_STREAM, uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            val chooser = Intent.createChooser(send, shareChooser)
                            chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            context.startActivity(chooser)
                            if (crashText != null) {
                                AppLog.clearCrashFile(context)
                            }
                        } catch (_: Exception) {
                            UiMessage.show(shareFailedText)
                        }
                    },
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.bug_report_share))
                }
                OutlinedButton(
                    onClick = {
                        try {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(BugReport.REPORT_PAGE)))
                        } catch (_: Exception) {
                            UiMessage.show(noBrowserText)
                        }
                    },
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.bug_report_open_page))
                }
            }

            Text(
                stringResource(R.string.bug_report_note_nothing_sent),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                stringResource(R.string.bug_report_note_private),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun ReportFact(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.width(110.dp)
        )
        Text(text = value, style = MaterialTheme.typography.bodyMedium)
    }
}
