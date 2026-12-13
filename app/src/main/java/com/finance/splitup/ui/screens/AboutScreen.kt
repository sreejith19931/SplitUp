package com.finance.splitup.ui.screens

import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.finance.splitup.BuildConfig
import com.finance.splitup.R
import com.finance.splitup.data.UpdateChecker
import com.finance.splitup.ui.components.LogoStyle
import com.finance.splitup.ui.components.SplitUpLogo
import com.finance.splitup.ui.theme.SplitUpType

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(
    onBack: () -> Unit,
    onStartDemoTour: () -> Unit = {}
) {
    val context = LocalContext.current
    // Gap #34: short policy text that works offline.
    var showPrivacyDialog by remember { mutableStateOf(false) }
    var showTermsDialog by remember { mutableStateOf(false) }
    var showWhatsNewDialog by remember { mutableStateOf(false) }

    // Gap #35: what changed, without leaving the app.
    if (showWhatsNewDialog) {
        AlertDialog(
            onDismissRequest = { showWhatsNewDialog = false },
            title = { Text(stringResource(R.string.about_whats_new_title, BuildConfig.VERSION_NAME)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.about_whats_new_1))
                    Text(stringResource(R.string.about_whats_new_2))
                    Text(stringResource(R.string.about_whats_new_3))
                    Text(stringResource(R.string.about_whats_new_4))
                    Text(stringResource(R.string.about_whats_new_5))
                }
            },
            confirmButton = { TextButton(onClick = { showWhatsNewDialog = false }) { Text(stringResource(R.string.about_close)) } }
        )
    }
    val openWeb: (String) -> Unit = { url -> UpdateChecker.openReleaseUrl(context, url) }

    if (showPrivacyDialog) {
        AlertDialog(
            onDismissRequest = { showPrivacyDialog = false },
            title = { Text(stringResource(R.string.about_privacy_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.about_privacy_1))
                    Text(stringResource(R.string.about_privacy_2))
                    Text(stringResource(R.string.about_privacy_3))
                    Text(stringResource(R.string.about_privacy_4))
                    Text(stringResource(R.string.about_privacy_5))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showPrivacyDialog = false
                    openWeb("https://splitupfin.vercel.app/privacy")
                }) { Text(stringResource(R.string.about_open_full_policy)) }
            },
            dismissButton = { TextButton(onClick = { showPrivacyDialog = false }) { Text(stringResource(R.string.about_close)) } }
        )
    }

    if (showTermsDialog) {
        AlertDialog(
            onDismissRequest = { showTermsDialog = false },
            title = { Text(stringResource(R.string.about_terms_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.about_terms_1))
                    Text(stringResource(R.string.about_terms_2))
                    Text(stringResource(R.string.about_terms_3))
                    Text(stringResource(R.string.about_terms_4))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showTermsDialog = false
                    openWeb("https://splitupfin.vercel.app/terms")
                }) { Text(stringResource(R.string.about_open_full_terms)) }
            },
            dismissButton = { TextButton(onClick = { showTermsDialog = false }) { Text(stringResource(R.string.about_close)) } }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.about_title), fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.about_back))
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
                .navigationBarsPadding()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            Spacer(modifier = Modifier.height(12.dp))

            // App Logo & Version
            SplitUpLogo(size = 100.dp, style = LogoStyle.REFINED_CARD_SPLITUP)

            Text(
                text = stringResource(R.string.about_app_name),
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )

            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
            ) {
                Text(
                    text = stringResource(
                        R.string.about_version_line,
                        BuildConfig.VERSION_NAME,
                        BuildConfig.VERSION_CODE
                    ),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }

            Text(
                text = stringResource(R.string.about_tagline),
                fontSize = 15.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.Medium
            )

            // Quick Actions Row (GitHub, Website, Updates)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // GitHub Item
                QuickActionItem(
                    iconPainter = painterResource(id = R.drawable.ic_github),
                    imageVector = null,
                    label = stringResource(R.string.about_github),
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    onClick = {
                        UpdateChecker.openReleaseUrl(context, "https://github.com/sreejith19931/SplitUp")
                    }
                )

                // Website Item
                QuickActionItem(
                    iconPainter = null,
                    imageVector = Icons.Rounded.Language,
                    label = stringResource(R.string.about_website),
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    onClick = {
                        UpdateChecker.openReleaseUrl(context, "https://splitupfin.vercel.app")
                    }
                )

                // Play Store / Updates Item
                QuickActionItem(
                    iconPainter = null,
                    imageVector = Icons.Rounded.SystemUpdate,
                    label = stringResource(R.string.about_play_store),
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    onClick = {
                        val packageName = context.packageName
                        UpdateChecker.openReleaseUrl(context, "https://play.google.com/store/apps/details?id=$packageName")
                    }
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            // Tech Stack & Architecture Card
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(text = stringResource(R.string.about_arch_title), style = SplitUpType.SectionTitle, color = MaterialTheme.colorScheme.primary)
                    Text(
                        text = stringResource(R.string.about_arch_body),
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Privacy Guarantee Card
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(text = stringResource(R.string.about_privacy_card_title), style = SplitUpType.SectionTitle, color = MaterialTheme.colorScheme.primary)
                    Text(
                        text = stringResource(R.string.about_privacy_card_body),
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Legal & Financial Disclaimer Card
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(text = stringResource(R.string.about_legal_title), style = SplitUpType.CardTitle, color = MaterialTheme.colorScheme.onSurface)
                    Text(
                        text = stringResource(R.string.about_legal_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    // Gap #34: read the policy without a browser.
                    onClick = { showPrivacyDialog = true },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Rounded.PrivacyTip, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.about_privacy_policy), style = SplitUpType.Caption)
                }

                OutlinedButton(
                    onClick = { showTermsDialog = true },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Rounded.Gavel, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.about_terms), style = SplitUpType.Caption)
                }
            }

            TextButton(onClick = { showWhatsNewDialog = true }) {
                Text(stringResource(R.string.about_whats_new_link), style = SplitUpType.Caption)
            }

            var showLicensesDialog by remember { mutableStateOf(false) }

            Button(
                onClick = onStartDemoTour,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.about_replay_tour), fontWeight = FontWeight.Bold)
            }

            OutlinedButton(
                onClick = { showLicensesDialog = true },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Rounded.Code, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.about_licenses))
            }

            if (showLicensesDialog) {
                LicensesDialog(onDismiss = { showLicensesDialog = false })
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
fun QuickActionItem(
    iconPainter: Painter?,
    imageVector: ImageVector?,
    label: String,
    containerColor: Color,
    contentColor: Color,
    isLoading: Boolean = false,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = containerColor,
            modifier = Modifier.size(52.dp),
            tonalElevation = 2.dp
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.dp,
                        color = contentColor
                    )
                } else {
                    if (iconPainter != null) {
                        Icon(
                            painter = iconPainter,
                            contentDescription = label,
                            modifier = Modifier.size(24.dp),
                            tint = contentColor
                        )
                    } else if (imageVector != null) {
                        Icon(
                            imageVector = imageVector,
                            contentDescription = label,
                            modifier = Modifier.size(24.dp),
                            tint = contentColor
                        )
                    }
                }
            }
        }
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun LicensesDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.about_licenses), fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .heightIn(max = 300.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                LicenseItem("Jetpack Compose", "Apache 2.0", stringResource(R.string.about_license_compose))
                LicenseItem("Material 3", "Apache 2.0", stringResource(R.string.about_license_material))
                LicenseItem("Jetpack Room", "Apache 2.0", stringResource(R.string.about_license_room))
                LicenseItem("CameraX", "Apache 2.0", stringResource(R.string.about_license_camerax))
                LicenseItem("ZXing (Zebra Crossing)", "Apache 2.0", stringResource(R.string.about_license_zxing))
                LicenseItem("Coil", "Apache 2.0", stringResource(R.string.about_license_coil))
                LicenseItem("Retrofit & OkHttp", "Apache 2.0", stringResource(R.string.about_license_retrofit))
            }
        },
        confirmButton = {
            Button(onClick = onDismiss, shape = RoundedCornerShape(12.dp)) {
                Text(stringResource(R.string.about_close))
            }
        },
        shape = RoundedCornerShape(20.dp)
    )
}

@Composable
fun LicenseItem(name: String, license: String, desc: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = name, style = SplitUpType.ItemTitle, modifier = Modifier.weight(1f))
            Text(
                text = license,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                softWrap = false
            )
        }
        Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
