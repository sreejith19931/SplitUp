package com.finance.splitup.ui.screens

import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import com.finance.splitup.ui.theme.PayPalBrandBlue
import com.finance.splitup.ui.theme.CategoryFood
import com.finance.splitup.ui.theme.CategoryGroceries
import com.finance.splitup.ui.theme.CategoryTransport
import com.finance.splitup.ui.theme.CategoryShopping
import com.finance.splitup.ui.theme.CategoryBills
import com.finance.splitup.ui.theme.CategoryEntertainment
import com.finance.splitup.ui.theme.CategoryHealth
import com.finance.splitup.ui.theme.CategoryTravel
import com.finance.splitup.ui.theme.CategoryEducation
import com.finance.splitup.ui.theme.CategorySettlement
import com.finance.splitup.ui.theme.CategoryIncome
import com.finance.splitup.ui.theme.CategoryOther
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import com.finance.splitup.R
import com.finance.splitup.data.UiMessage
import com.finance.splitup.ui.theme.SplitUpType

/**
 * One-shot confetti burst used by celebratory dialogs. Runs for ~1.4s,
 * particles launch outward with gravity and fade; never loops.
 */
@Composable
fun ConfettiBurst(modifier: Modifier = Modifier) {
    val palette = listOf(
        // Deliberate festive palette — needs distinct hues in both themes.
        Color(0xFF3B82F6), Color(0xFF22C55E), Color(0xFFFACC15),
        Color(0xFFF97316), Color(0xFFEC4899), Color(0xFF8B5CF6)
    )
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        progress.animateTo(1f, animationSpec = tween(durationMillis = 1400, easing = LinearOutSlowInEasing))
    }
    val particles = remember {
        List(36) { i ->
            val angle = ((i / 36f) * 2.0 * PI + 0.35 * sin(i * 7.13)).toFloat()
            val speed = (0.62 + 0.38 * kotlin.math.abs(cos(i * 13.7))).toFloat()
            Triple(angle, speed, palette[i % palette.size])
        }
    }
    Canvas(modifier = modifier) {
        drawConfettiParticles(progress.value, particles)
    }
}

private fun DrawScope.drawConfettiParticles(
    t: Float,
    particles: List<Triple<Float, Float, Color>>
) {
    if (t >= 1f) return
    val alpha = (1f - t).coerceIn(0f, 1f)
    val baseRadius = 4.dp.toPx()
    particles.forEach { (angle, speed, color) ->
        val dist = t * speed * size.height * 0.85f
        val x = size.width / 2f + cos(angle) * dist * 0.75f
        val y = size.height * 0.3f + sin(angle) * dist * 0.75f + t * t * size.height * 0.55f
        drawCircle(
            color = color.copy(alpha = alpha),
            radius = baseRadius * (1f - 0.45f * t),
            center = Offset(x, y)
        )
    }
}

fun getInitials(name: String): String {
    val parts = name.trim().split("\\s+".toRegex())
    return if (parts.size >= 2) {
        "${parts[0].take(1)}${parts[1].take(1)}".uppercase()
    } else if (parts.isNotEmpty() && parts[0].isNotEmpty()) {
        parts[0].take(2).uppercase()
    } else {
        "U"
    }
}

/** True when a member string refers to the signed-in user — "You", their
 *  display name, a First-Last-initial short form of it, or their email.
 *  Display layers use this to render the user's own name as "You"; stored
 *  data keeps the real name so every other member still sees it. */
fun isSelfDisplayName(name: String, selfName: String, selfEmail: String = ""): Boolean {
    if (name.isBlank()) return false
    if (name.equals("You", ignoreCase = true)) return true
    val n = name.trim().lowercase()
    val raw = name.trim()
    val s = selfName.trim()
    // Name checks are EXACT. Two accounts can carry the same name differing in
    // one letter's case, and a case-folded match turned a payment between them
    // into "You to You" (two-phone QA, 11 Dec).
    if (s.isNotBlank()) {
        if (raw == s) return true
        val parts = s.split(Regex("\\s+"))
        if (parts.size >= 2 && parts.last().isNotEmpty()) {
            val shortForm = "${parts.first()} ${parts.last().first()}"
            if (raw == shortForm) return true
        } else if (parts.isNotEmpty() && parts.first().isNotEmpty() && raw == parts.first()) {
            // Single-word names: "Sreejith" is still self
            if (s.contains(' ') == false) return true
        }
    }
    val e = selfEmail.trim().lowercase()
    if (e.isNotBlank() && (n == e || (e.contains('@') && n == e.substringBefore('@')))) return true
    return false
}

/** Rewrite stored "Payment: X to Y" settlement titles (and similar) for the
 *  CURRENT viewer: any side that refers to the signed-in user displays as
 *  "You". The stored title is untouched — only this device's rendering. */
fun selfAwarePaymentTitle(title: String, selfName: String): String {
    val m = Regex("^Payment:\\s*(.+?)\\s+to\\s+(.+)$", RegexOption.IGNORE_CASE).find(title.trim()) ?: return title
    val (from, to) = m.destructured
    val shown = { side: String -> if (isSelfDisplayName(side, selfName)) "You" else side }
    return "Payment: ${shown(from)} to ${shown(to)}"
}

fun String.parseAmount(): Double {
    if (this.isBlank()) return 0.0
    val cleaned = this.replace(Regex("""[$€£₹\s]"""), "")
    val normalized = if (cleaned.contains(",") && cleaned.contains(".")) {
        val lastComma = cleaned.lastIndexOf(',')
        val lastDot = cleaned.lastIndexOf('.')
        if (lastComma > lastDot) {
            cleaned.replace(".", "").replace(",", ".")
        } else {
            cleaned.replace(",", "")
        }
    } else if (cleaned.contains(",")) {
        cleaned.replace(",", ".")
    } else {
        cleaned
    }
    val value = normalized.toDoubleOrNull() ?: return 0.0
    // Infinity / NaN / absurd overflow must never reach money math.
    if (!value.isFinite()) return 0.0
    return value
}

fun formatInputNumber(value: Double): String {
    if (value <= 0.0) return ""
    return if (value % 1.0 == 0.0) {
        value.toLong().toString()
    } else {
        com.finance.splitup.data.LocaleFormats.fixed2(value)
    }
}

fun filterPriceInput(input: String): String {
    val isNegative = input.startsWith("-")
    val filtered = input.filter { it.isDigit() || it == '.' || it == ',' }
    var hasSeparator = false
    val result = StringBuilder()
    if (isNegative) {
        result.append("-")
    }
    for (ch in filtered) {
        if (ch == '.' || ch == ',') {
            if (!hasSeparator) {
                hasSeparator = true
                result.append(ch)
            }
        } else {
            result.append(ch)
        }
    }
    return result.toString()
}

/**
 * Amount/budget text filter: digits plus at most one decimal separator (dot
 * or comma, whichever the keyboard offers), at most [maxDecimals] digits after
 * it, and a hard character cap. The old digit-only filter turned 12,50 into
 * 1250 and silently multiplied the budget by 100.
 */
fun filterDecimalInput(input: String, maxDecimals: Int = 2, maxLength: Int = 12): String {
    val result = StringBuilder()
    var seenSeparator = false
    var decimals = 0
    for (ch in input) {
        if (ch.isDigit()) {
            if (result.length >= maxLength) break
            if (seenSeparator) {
                if (decimals >= maxDecimals) continue
                decimals++
            }
            result.append(ch)
        } else if ((ch == '.' || ch == ',') && !seenSeparator) {
            if (result.length >= maxLength) break
            seenSeparator = true
            result.append(ch)
        }
    }
    return result.toString()
}

fun detectCategoryFromTitle(title: String): String {
    return com.finance.splitup.data.CategoryDetector.detectCategoryFromTitle(title)
}

@Composable
fun AnimatedAmountText(
    targetAmount: Double,
    currencySymbol: String = "€",
    prefix: String = "",
    suffix: String = "",
    fontSize: androidx.compose.ui.unit.TextUnit = 22.sp,
    fontWeight: FontWeight = FontWeight.ExtraBold,
    color: Color = MaterialTheme.colorScheme.onSurface,
    style: androidx.compose.ui.text.TextStyle = MaterialTheme.typography.titleMedium,
    decimalPlaces: Int = 2,
    durationMillis: Int = 850,
    modifier: Modifier = Modifier
) {
    // Money moves in cents, never in Float: a big balance lost digits in
    // targetAmount.toFloat(). The first draw shows the value; a later change
    // animates from the value already on screen, not from zero.
    val targetMinor = remember(targetAmount) {
        com.finance.splitup.domain.MoneyMath.toMinorUnits(targetAmount)
    }
    // The progress of the move is a fraction; the money itself is a Long, so
    // no digit is lost. The first draw shows the amount at once.
    val progress = remember { androidx.compose.animation.core.Animatable(0f) }
    var renderedMinor by remember { mutableStateOf(targetMinor) }
    var fromMinor by remember { mutableStateOf(targetMinor) }

    LaunchedEffect(targetMinor) {
        fromMinor = renderedMinor
        progress.snapTo(0f)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = androidx.compose.animation.core.tween(
                durationMillis = durationMillis,
                easing = androidx.compose.animation.core.FastOutSlowInEasing
            )
        )
        renderedMinor = targetMinor
    }

    val animatedMinor = fromMinor + ((targetMinor - fromMinor) * progress.value).toLong()

    val formattedText = remember(animatedMinor, currencySymbol, prefix, suffix, decimalPlaces) {
        val amount = com.finance.splitup.domain.MoneyMath.fromMinorUnits(animatedMinor)
        "$prefix$currencySymbol${com.finance.splitup.data.LocaleFormats.amount(amount, decimalPlaces)}$suffix"
    }

    Text(
        text = formattedText,
        fontSize = fontSize,
        fontWeight = fontWeight,
        color = color,
        style = style,
        modifier = modifier
    )
}

@Composable
fun MemberAvatar(
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
    backgroundColor: Color = MaterialTheme.colorScheme.primaryContainer,
    textColor: Color = MaterialTheme.colorScheme.onPrimaryContainer
) {
    val avatarDescription = stringResource(R.string.common_avatar_of, name)
    Surface(
        modifier = modifier
            .size(size)
            .semantics { contentDescription = avatarDescription },
        shape = CircleShape,
        color = backgroundColor
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = getInitials(name),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = textColor
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwipeableItemContainer(
    onDelete: () -> Unit,
    onEdit: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val dismissState = rememberSwipeToDismissBoxState()
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current

    androidx.compose.runtime.LaunchedEffect(dismissState.targetValue) {
        when (dismissState.targetValue) {
            SwipeToDismissBoxValue.EndToStart -> {
                haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                onDelete()
                dismissState.snapTo(SwipeToDismissBoxValue.Settled)
            }
            SwipeToDismissBoxValue.StartToEnd -> {
                haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                onEdit()
                dismissState.snapTo(SwipeToDismissBoxValue.Settled)
            }
            SwipeToDismissBoxValue.Settled -> {}
        }
    }

    SwipeToDismissBox(
        state = dismissState,
        modifier = modifier,
        backgroundContent = {
            val direction = dismissState.dismissDirection
            val color = when (direction) {
                SwipeToDismissBoxValue.EndToStart -> MaterialTheme.colorScheme.error
                SwipeToDismissBoxValue.StartToEnd -> MaterialTheme.colorScheme.primary
                else -> Color.Transparent
            }
            val alignment = when (direction) {
                SwipeToDismissBoxValue.EndToStart -> Alignment.CenterEnd
                SwipeToDismissBoxValue.StartToEnd -> Alignment.CenterStart
                else -> Alignment.Center
            }
            val icon = when (direction) {
                SwipeToDismissBoxValue.EndToStart -> Icons.Rounded.Delete
                SwipeToDismissBoxValue.StartToEnd -> Icons.Rounded.Edit
                else -> null
            }

            Surface(
                modifier = Modifier.fillMaxSize(),
                shape = RoundedCornerShape(12.dp),
                color = color
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp),
                    contentAlignment = alignment
                ) {
                    if (icon != null) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = Color.White
                        )
                    }
                }
            }
        },
        content = {
            content()
        }
    )
}

fun getCategoryColor(category: String): Color {
    return when (category) {
        com.finance.splitup.data.ExpenseCategories.FOOD -> CategoryFood
        com.finance.splitup.data.ExpenseCategories.GROCERIES -> CategoryGroceries
        com.finance.splitup.data.ExpenseCategories.TRANSPORT -> CategoryTransport
        com.finance.splitup.data.ExpenseCategories.SHOPPING -> CategoryShopping
        com.finance.splitup.data.ExpenseCategories.BILLS -> CategoryBills
        com.finance.splitup.data.ExpenseCategories.ENTERTAINMENT -> CategoryEntertainment
        com.finance.splitup.data.ExpenseCategories.HEALTH -> CategoryHealth
        com.finance.splitup.data.ExpenseCategories.TRAVEL -> CategoryTravel
        com.finance.splitup.data.ExpenseCategories.EDUCATION -> CategoryEducation
        com.finance.splitup.data.ExpenseCategories.SETTLEMENT -> CategorySettlement
        com.finance.splitup.data.ExpenseCategories.INCOME -> CategoryIncome
        else -> CategoryOther
    }
}

fun getCategoryIcon(category: String): ImageVector {
    return when (category) {
        com.finance.splitup.data.ExpenseCategories.FOOD -> Icons.Rounded.Restaurant
        com.finance.splitup.data.ExpenseCategories.GROCERIES -> Icons.Rounded.LocalGroceryStore
        com.finance.splitup.data.ExpenseCategories.TRANSPORT -> Icons.Rounded.DirectionsCar
        com.finance.splitup.data.ExpenseCategories.SHOPPING -> Icons.Rounded.ShoppingBag
        com.finance.splitup.data.ExpenseCategories.BILLS -> Icons.AutoMirrored.Rounded.ReceiptLong
        com.finance.splitup.data.ExpenseCategories.ENTERTAINMENT -> Icons.Rounded.Movie
        com.finance.splitup.data.ExpenseCategories.HEALTH -> Icons.Rounded.LocalHospital
        com.finance.splitup.data.ExpenseCategories.TRAVEL -> Icons.Rounded.Flight
        com.finance.splitup.data.ExpenseCategories.EDUCATION -> Icons.Rounded.School
        com.finance.splitup.data.ExpenseCategories.INCOME -> Icons.Rounded.AttachMoney
        else -> Icons.Rounded.Category
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DatePickerFieldToModal(
    selectedDateText: String,
    onDateSelected: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String = ""
) {
    var showDatePickerDialog by remember { mutableStateOf(false) }
    val defaultLabel = stringResource(R.string.common_expense_date)
    val shownLabel = if (label.isBlank()) defaultLabel else label

    // A real button with a label: TalkBack used to announce a disabled text
    // field and never said what the invisible click box did.
    Column(modifier = modifier) {
        Text(
            text = shownLabel,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(4.dp))
        OutlinedButton(
            onClick = { showDatePickerDialog = true },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
        ) {
            Icon(
                imageVector = androidx.compose.material.icons.Icons.Rounded.CalendarToday,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = selectedDateText,
                modifier = Modifier.weight(1f),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
            )
            Icon(
                imageVector = androidx.compose.material.icons.Icons.Rounded.DateRange,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
        }
    }

    if (showDatePickerDialog) {
        val initialMillis = remember(selectedDateText) {
            // Use the shared parser (handles "Today", "MMM dd, yyyy, h:mm a", etc.)
            // so the calendar opens on the receipt/expense's real date.
            try {
                // Material3 DatePickerState expects UTC-midnight millis; using the
                // system zone shifted the opening day one back for positive offsets (CET).
                com.finance.splitup.data.DateUtils.parseExpenseDate(selectedDateText)
                    .atStartOfDay(java.time.ZoneOffset.UTC)
                    .toInstant()
                    .toEpochMilli()
            } catch (_: Exception) {
                System.currentTimeMillis()
            }
        }
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = initialMillis,
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean {
                    return utcTimeMillis <= System.currentTimeMillis()
                }
            }
        )
        DatePickerDialog(
            onDismissRequest = { showDatePickerDialog = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { millis ->
                            val formatter = java.time.format.DateTimeFormatter.ofPattern("MMM dd, yyyy", java.util.Locale.US)
                            val instant = java.time.Instant.ofEpochMilli(millis)
                            val localDate = instant.atZone(java.time.ZoneId.of("UTC")).toLocalDate()
                            val formatted = localDate.format(formatter)
                            onDateSelected(formatted)
                        }
                        showDatePickerDialog = false
                    }
                ) {
                    Text(stringResource(R.string.common_select), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePickerDialog = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }
}

@Composable
fun ReceiptImageViewerDialog(
    imagePath: String,
    onDismiss: () -> Unit
) {
    val bitmap = remember(imagePath) {
        try {
            android.graphics.BitmapFactory.decodeFile(imagePath)?.asImageBitmap()
        } catch (_: Exception) {
            null
        }
    }

    var scale by remember { mutableStateOf(1f) }
    var offsetX by remember { mutableStateOf(0f) }
    var offsetY by remember { mutableStateOf(0f) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.AutoMirrored.Rounded.ReceiptLong, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(stringResource(R.string.common_receipt_photo_title), style = SplitUpType.SectionTitle)
            }
        },
        text = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    // A share of the screen, so a short phone or a large font
                    // still shows the buttons of the dialog.
                    .heightIn(max = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.5f).dp)
                    .aspectRatio(0.75f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.Black.copy(alpha = 0.05f))
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            scale = (scale * zoom).coerceIn(1f, 4f)
                            if (scale > 1f) {
                                offsetX += pan.x
                                offsetY += pan.y
                            } else {
                                offsetX = 0f
                                offsetY = 0f
                            }
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap,
                        contentDescription = stringResource(R.string.common_receipt_photo_desc),
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer(
                                scaleX = scale,
                                scaleY = scale,
                                translationX = offsetX,
                                translationY = offsetY
                            )
                            .clip(RoundedCornerShape(12.dp))
                    )
                } else {
                    Text(stringResource(R.string.common_receipt_photo_failed), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (scale > 1f) {
                    TextButton(onClick = { scale = 1f; offsetX = 0f; offsetY = 0f }) {
                        Text(stringResource(R.string.common_reset))
                    }
                }
                Button(onClick = onDismiss) {
                    Text(stringResource(R.string.common_close))
                }
            }
        }
    )
}

@Composable
fun WhatsAppInviteDialog(
    memberName: String,
    groupName: String,
    groupId: String,
    onDismiss: () -> Unit,
    /** The token link from the view model. Null keeps the old link. */
    inviteUrl: String? = null
) {
    val context = LocalContext.current
    val clipboardManager = androidx.compose.ui.platform.LocalClipboardManager.current
    val inviteUrl = inviteUrl ?: "https://splitupfin.vercel.app/invite?groupId=$groupId"
    val inviteMessage = stringResource(R.string.common_whatsapp_message, memberName, groupName, inviteUrl)
    val copiedMessage = stringResource(R.string.common_invite_link_copied)
    val shareChooserTitle = stringResource(R.string.common_share_app_invite)
    // Without WhatsApp the button opens the share sheet, so its label follows.
    val hasWhatsApp = remember(context) {
        try {
            context.packageManager.getPackageInfo("com.whatsapp", 0)
            true
        } catch (_: Exception) {
            false
        }
    }
    // Finding #63: the link appears once, in one clear line.

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.common_whatsapp_title), fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.common_whatsapp_body, memberName))
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp)
                        .clickable {
                            clipboardManager.setText(androidx.compose.ui.text.AnnotatedString(inviteUrl))
                            UiMessage.show(copiedMessage)
                        }
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = inviteUrl,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = stringResource(R.string.common_tap_to_copy),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        setPackage("com.whatsapp")
                        putExtra(Intent.EXTRA_TEXT, inviteMessage)
                    }
                    try {
                        context.startActivity(intent)
                    } catch (_: Exception) {
                        val fallback = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, inviteMessage)
                        }
                        context.startActivity(Intent.createChooser(fallback, shareChooserTitle))
                    }
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary)
            ) {
                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    if (hasWhatsApp) stringResource(R.string.common_send_via_whatsapp)
                    else stringResource(R.string.common_share_invite_link),
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_later))
            }
        }
    )
}

@Composable
fun ProfileQRCodeDialog(
    name: String,
    email: String,
    onDismiss: () -> Unit
) {
    val userToken = remember(email) {
        val hashBytes = java.security.MessageDigest.getInstance("SHA-256").digest(email.toByteArray())
        hashBytes.take(8).joinToString("") { "%02x".format(it) }
    }
    // The email travels in the payload: the scanning app resolves it to a
    // friend entry (MainActivity routes ?email= to addRecentFriend). Without
    // it the QR opened the app and then did nothing.
    val qrText = "https://splitupfin.vercel.app/user?id=$userToken&name=${java.net.URLEncoder.encode(name, "UTF-8")}&email=${java.net.URLEncoder.encode(email, "UTF-8")}"
    val qrBitmap by produceState<android.graphics.Bitmap?>(initialValue = null, qrText) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            try {
                val writer = com.google.zxing.qrcode.QRCodeWriter()
                val hints = mapOf(com.google.zxing.EncodeHintType.MARGIN to 1)
                val bitMatrix = writer.encode(qrText, com.google.zxing.BarcodeFormat.QR_CODE, 256, 256, hints)
                val width = bitMatrix.width
                val height = bitMatrix.height
                val bmp = android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.RGB_565)
                for (x in 0 until width) {
                    for (y in 0 until height) {
                        bmp.setPixel(x, y, if (bitMatrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
                    }
                }
                bmp
            } catch (_: Exception) {
                null
            }
        }
    }

    // The address is masked until the owner asks to see it: this screen is held
    // up in public.
    var showEmail by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.common_qr_title), fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().padding(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                MemberAvatar(name = name, size = 64.dp)
                Text(name, style = SplitUpType.SectionTitle)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = if (showEmail) email else com.finance.splitup.data.EmailMask.mask(email),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(onClick = { showEmail = !showEmail }) {
                        Text(
                            if (showEmail) stringResource(R.string.common_hide_email)
                            else stringResource(R.string.common_show_email),
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
                
                val currentQr = qrBitmap
                if (currentQr != null) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color.White,
                        modifier = Modifier.padding(8.dp)
                    ) {
                        Image(
                            bitmap = currentQr.asImageBitmap(),
                            contentDescription = stringResource(R.string.common_qr_desc),
                            // A share of the width, so a small phone with a
                            // large font still shows the button below.
                            modifier = Modifier
                                .size((androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp * 0.45f).dp)
                                .padding(12.dp)
                        )
                    }
                } else {
                    Text(stringResource(R.string.common_qr_failed), color = MaterialTheme.colorScheme.error)
                }
                Text(stringResource(R.string.common_qr_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text(stringResource(R.string.common_done))
            }
        }
    )
}

@Composable
fun ReceiptLineItemsBreakdownView(
    lineItems: List<com.finance.splitup.data.ReceiptLineItem>,
    currencySymbol: String,
    modifier: Modifier = Modifier
) {
    if (lineItems.isEmpty()) return

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ReceiptLong,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(text = stringResource(R.string.common_receipt_breakdown, lineItems.size), style = SplitUpType.ChipLabel, color = MaterialTheme.colorScheme.primary)
                }
                Text(text = "$currencySymbol${com.finance.splitup.data.LocaleFormats.fixed2(lineItems.sumOf { it.price })}", style = SplitUpType.ChipLabel, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            lineItems.forEach { item ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.name,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                        )
                        if (item.assignedTo.isNotEmpty()) {
                            Text(
                                text = stringResource(R.string.common_assigned_to, item.assignedTo.joinToString(", ")),
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                        }
                    }
                    Text(text = if (item.price < 0) "-$currencySymbol${com.finance.splitup.data.LocaleFormats.fixed2(kotlin.math.abs(item.price))}" else "$currencySymbol${com.finance.splitup.data.LocaleFormats.fixed2(item.price)}", style = SplitUpType.ChipLabelMedium, color = if (item.price < 0) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }
}

@Composable
fun PayPalLoginDialog(
    onDismiss: () -> Unit,
    onPayPalHandleRetrieved: (String) -> Unit
) {
    val context = LocalContext.current
    var paypalEmailInput by remember { mutableStateOf("") }
    val browserFailedText = stringResource(R.string.common_browser_failed)
    val paypalConnectedFormat = stringResource(R.string.common_paypal_connected)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(36.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Rounded.AccountBalanceWallet,
                            contentDescription = stringResource(R.string.common_payment_handle),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Text(stringResource(R.string.common_paypal_title), style = SplitUpType.SectionTitle)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = stringResource(R.string.common_paypal_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = paypalEmailInput,
                    onValueChange = { paypalEmailInput = it },
                    label = { Text(stringResource(R.string.common_paypal_label)) },
                    placeholder = { Text(stringResource(R.string.common_paypal_placeholder)) },
                    leadingIcon = { Icon(Icons.Rounded.AccountBalanceWallet, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )

                Button(
                    onClick = {
                        val uri = android.net.Uri.parse("https://www.paypal.com/signin")
                        val intent = Intent(Intent.ACTION_VIEW, uri)
                        try {
                            context.startActivity(intent)
                        } catch (_: Exception) {
                            UiMessage.show(browserFailedText)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = PayPalBrandBlue, contentColor = Color.White)
                ) {
                    Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.common_paypal_signin), fontWeight = FontWeight.Bold)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (paypalEmailInput.isNotBlank()) {
                        val handle = if (paypalEmailInput.contains("@") || paypalEmailInput.startsWith("paypal.me/")) {
                            paypalEmailInput.trim()
                        } else {
                            "paypal.me/${paypalEmailInput.trim().removePrefix("@")}"
                        }
                        onPayPalHandleRetrieved(handle)
                        UiMessage.show(String.format(Locale.getDefault(), paypalConnectedFormat, handle))
                        onDismiss()
                    }
                },
                enabled = paypalEmailInput.isNotBlank(),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(stringResource(R.string.common_paypal_confirm), fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel))
            }
        }
    )
}






