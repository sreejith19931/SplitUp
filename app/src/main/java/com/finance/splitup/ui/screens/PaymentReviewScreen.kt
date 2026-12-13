package com.finance.splitup.ui.screens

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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.finance.splitup.R
import com.finance.splitup.data.Currencies
import com.finance.splitup.data.LocaleFormats
import com.finance.splitup.data.PendingPayment
import com.finance.splitup.ui.theme.SplitUpType
import com.finance.splitup.viewmodel.FinanceViewModel
import java.text.DateFormat
import java.util.Date

/** Lists payments the notification detector found, waiting for review.
 *  Reached by tapping a payment-detection notification (including the
 *  collapsed group, which carries no per-item extras) or from the
 *  Dashboard banner. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaymentReviewScreen(
    viewModel: FinanceViewModel,
    onBack: () -> Unit,
    onAddPayment: (PendingPayment) -> Unit
) {
    val pendingPayments by viewModel.pendingPayments.collectAsState()

    // The detector may have stored items while the app was closed and this
    // ViewModel instance is stale — reload when the screen opens.
    LaunchedEffect(Unit) { viewModel.refreshPendingPayments() }

    // The date follows the device language; the time uses the platform's own
    // short form, so no screen builds its own pattern.
    val timeFormatter = remember { DateFormat.getTimeInstance(DateFormat.SHORT) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.payment_review_title), style = SplitUpType.ScreenSubtitle) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.payment_review_back))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        }
    ) { innerPadding ->
        if (pendingPayments.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(Icons.Rounded.NotificationsActive, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(56.dp))
                Spacer(modifier = Modifier.height(12.dp))
                Text(stringResource(R.string.payment_review_empty_title), style = SplitUpType.CardTitle)
                Text(
                    stringResource(R.string.payment_review_empty_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                stringResource(R.string.payment_review_count, pendingPayments.size),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            pendingPayments.forEach { payment ->
                val symbol = Currencies.getSymbol(payment.currency)
                val amountText = symbol + LocaleFormats.fixed2(payment.amount)
                val typeLabel = if (payment.isIncome) {
                    stringResource(R.string.payment_review_type_income)
                } else {
                    stringResource(R.string.payment_review_type_expense)
                }
                val detectedDate = LocaleFormats.mediumDate(
                    java.time.Instant.ofEpochMilli(payment.detectedAt)
                        .atZone(java.time.ZoneId.systemDefault())
                        .toLocalDate()
                )

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    payment.title.ifBlank { stringResource(R.string.payment_review_unknown_title) },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1
                                )
                                Text(
                                    "$typeLabel · ${payment.category} · $detectedDate, ${timeFormatter.format(Date(payment.detectedAt))}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = (if (payment.isIncome) "+" else "-") + amountText,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (payment.isIncome) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = { onAddPayment(payment) },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.payment_review_add), style = SplitUpType.ChipLabel, maxLines = 1, softWrap = false)
                            }
                            OutlinedButton(
                                onClick = { viewModel.removePendingPayment(payment.id) },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.payment_review_dismiss), style = SplitUpType.ChipLabel, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
            }
        }
    }
}
