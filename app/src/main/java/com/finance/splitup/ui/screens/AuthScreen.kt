package com.finance.splitup.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ExitToApp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.finance.splitup.data.AppLog
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.NoCredentialException
import com.finance.splitup.ui.components.LogoStyle
import com.finance.splitup.ui.components.SplitUpLogo
import com.finance.splitup.viewmodel.AuthState
import com.finance.splitup.viewmodel.AuthViewModel
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import com.finance.splitup.R
import com.finance.splitup.data.UiMessage
import com.finance.splitup.ui.theme.SplitUpType

@Composable
fun GoogleLogo(modifier: Modifier = Modifier) {
    val p1 = remember { androidx.compose.ui.graphics.vector.PathParser().parsePathString("M22.56 12.25c0-.78-.07-1.53-.2-2.25H12v4.26h5.92c-.26 1.37-1.04 2.53-2.21 3.31v2.77h3.57c2.08-1.92 3.28-4.74 3.28-8.09z").toPath() }
    val p2 = remember { androidx.compose.ui.graphics.vector.PathParser().parsePathString("M12 23c2.97 0 5.46-.98 7.28-2.66l-3.57-2.77c-.98.66-2.23 1.06-3.71 1.06-2.86 0-5.29-1.93-6.16-4.53H2.18v2.84C3.99 20.53 7.7 23 12 23z").toPath() }
    val p3 = remember { androidx.compose.ui.graphics.vector.PathParser().parsePathString("M5.84 14.09c-.22-.66-.35-1.36-.35-2.09s.13-1.43.35-2.09V7.06H2.18C1.43 8.55 1 10.22 1 12s.43 3.45 1.18 4.94l2.85-2.22.81-.63z").toPath() }
    val p4 = remember { androidx.compose.ui.graphics.vector.PathParser().parsePathString("M12 5.38c1.62 0 3.06.56 4.21 1.64l3.15-3.15C17.45 2.09 14.97 1 12 1 7.7 1 3.99 3.47 2.18 7.06l3.66 2.84c.87-2.6 3.3-4.52 6.16-4.52z").toPath() }

    Canvas(modifier = modifier) {
        val scaleX = size.width / 24f
        val scaleY = size.height / 24f
        drawContext.transform.scale(scaleX, scaleY, Offset.Zero)
        // Google brand colors — fixed by brand guidelines, intentionally not theme constants.
        drawPath(p1, Color(0xFF4285F4))
        drawPath(p2, Color(0xFF34A853))
        drawPath(p3, Color(0xFFFBBC05))
        drawPath(p4, Color(0xFFEA4335))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AuthScreen(
    authViewModel: AuthViewModel,
    onLoginSuccess: () -> Unit
) {
    val authState by authViewModel.authState.collectAsState()
    var isSignUp by remember { mutableStateOf(false) }
    var firstName by remember { mutableStateOf("") }
    var lastName by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }

    val isLoading = authState is AuthState.Loading
    val context = LocalContext.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val coroutineScope = rememberCoroutineScope()
    val webClientId = androidx.compose.ui.res.stringResource(com.finance.splitup.R.string.default_web_client_id)

    // Read once here: a click handler cannot call stringResource.
    val errorNames = stringResource(R.string.auth_error_names)
    val errorEmail = stringResource(R.string.auth_error_email)
    val errorPasswordEmpty = stringResource(R.string.auth_error_password_empty)
    val errorPasswordMismatch = stringResource(R.string.auth_error_password_mismatch)
    val errorNoGoogle = stringResource(R.string.auth_error_no_google_account)
    val errorGoogleNotSetup = stringResource(R.string.auth_error_google_not_setup)
    val signOutBlockedText = stringResource(R.string.settings_sign_out_unsynced_blocked)

    fun submitForm() {
        keyboardController?.hide()
        if (isSignUp) {
            if (firstName.isBlank() || lastName.isBlank()) {
                authViewModel.setCustomError(errorNames)
                return
            }
            if (!authViewModel.isValidEmail(email)) {
                authViewModel.setCustomError(errorEmail)
                return
            }
            if (password.isBlank() || confirmPassword.isBlank()) {
                authViewModel.setCustomError(errorPasswordEmpty)
                return
            }
            if (password != confirmPassword) {
                authViewModel.setCustomError(errorPasswordMismatch)
                return
            }
            authViewModel.signUpWithEmail(email, password, "$firstName $lastName".trim())
        } else {
            if (!authViewModel.isValidEmail(email)) {
                authViewModel.setCustomError(errorEmail)
                return
            }
            authViewModel.signInWithEmail(email, password)
        }
    }

    when (val state = authState) {
        is AuthState.Authenticated -> {
            LaunchedEffect(Unit) {
                onLoginSuccess()
            }
        }
        is AuthState.EmailVerificationPending -> {
            EmailVerificationScreen(
                authViewModel = authViewModel,
                userEmail = state.user.email ?: email,
                onResend = { authViewModel.resendEmailVerification() },
                onCheckStatus = { authViewModel.checkEmailVerificationStatus() },
                onSignOut = {
                    val blocked = signOutBlockedText
                    authViewModel.signOut(onSyncFailed = { UiMessage.showLong(blocked) })
                },
                message = authViewModel.verificationMessage,
                isResending = authViewModel.isResendingEmail
            )
            return
        }
        else -> {}
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (isSignUp) stringResource(R.string.auth_create_account) else stringResource(R.string.auth_welcome),
                        fontWeight = FontWeight.Bold
                    )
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
                .systemBarsPadding()
                .imePadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            SplitUpLogo(
                modifier = Modifier.width(180.dp),
                style = LogoStyle.ANIMATED_LAUNCH
            )

            Spacer(modifier = Modifier.height(16.dp))

            // Mode Selector Segmented Buttons
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = !isSignUp,
                    onClick = {
                        isSignUp = false
                        authViewModel.clearError()
                    },
                    enabled = !isLoading,
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    icon = {
                        Icon(
                            imageVector = Icons.Rounded.AccountCircle,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                ) {
                    Text(stringResource(R.string.auth_sign_in))
                }
                SegmentedButton(
                    selected = isSignUp,
                    onClick = {
                        isSignUp = true
                        authViewModel.clearError()
                    },
                    enabled = !isLoading,
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    icon = {
                        Icon(
                            imageVector = Icons.Rounded.PersonAdd,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                ) {
                    Text(stringResource(R.string.auth_create_account))
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            AnimatedContent(
                targetState = isSignUp,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "AuthFormAnimation"
            ) { targetIsSignUp ->
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (targetIsSignUp) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = firstName,
                                onValueChange = { firstName = it },
                                enabled = !isLoading,
                                label = { Text(stringResource(R.string.auth_first_name)) },
                                leadingIcon = { Icon(Icons.Rounded.Person, contentDescription = null) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Next),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            )

                            OutlinedTextField(
                                value = lastName,
                                onValueChange = { lastName = it },
                                enabled = !isLoading,
                                label = { Text(stringResource(R.string.auth_last_name)) },
                                leadingIcon = { Icon(Icons.Rounded.PersonOutline, contentDescription = null) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Next),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                    }

                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it },
                        enabled = !isLoading,
                        label = { Text(stringResource(R.string.auth_email)) },
                        leadingIcon = { Icon(Icons.Rounded.Email, contentDescription = null) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        enabled = !isLoading,
                        label = { Text(stringResource(R.string.auth_password)) },
                        leadingIcon = { Icon(Icons.Rounded.Lock, contentDescription = null) },
                        visualTransformation = if (passwordVisible) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                Icon(
                                    imageVector = if (passwordVisible) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                                    contentDescription = if (passwordVisible) {
                                        stringResource(R.string.auth_hide_password)
                                    } else {
                                        stringResource(R.string.auth_show_password)
                                    }
                                )
                            }
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = if (targetIsSignUp) ImeAction.Next else ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(onDone = { submitForm() }),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (!targetIsSignUp) {
                        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                            TextButton(
                                enabled = !isLoading,
                                onClick = {
                                    authViewModel.sendPasswordResetEmail(
                                        email = email,
                                        onSuccess = { msg ->
                                            UiMessage.showLong(msg)
                                        },
                                        onError = { err ->
                                            UiMessage.showLong(err)
                                        }
                                    )
                                }
                            ) {
                                Text(stringResource(R.string.auth_forgot_password), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }

                    if (targetIsSignUp && password.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        val lengthOk = password.length >= 8
                        val hasUpper = password.any { it.isUpperCase() }
                        val hasDigit = password.any { it.isDigit() }
                        val hasSpecial = password.any { !it.isLetterOrDigit() }

                        val requirements = listOf(
                            stringResource(R.string.auth_requirement_length) to lengthOk,
                            stringResource(R.string.auth_requirement_uppercase) to hasUpper,
                            stringResource(R.string.auth_requirement_number) to hasDigit,
                            stringResource(R.string.auth_requirement_special) to hasSpecial
                        )

                        OptIn(ExperimentalLayoutApi::class)
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            requirements.forEach { (label, isMet) ->
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (isMet) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                    contentColor = if (isMet) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (isMet) FontWeight.SemiBold else FontWeight.Normal,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }

                    if (targetIsSignUp) {
                        Spacer(modifier = Modifier.height(12.dp))

                        OutlinedTextField(
                            value = confirmPassword,
                            onValueChange = { confirmPassword = it },
                            enabled = !isLoading,
                            label = { Text(stringResource(R.string.auth_confirm_password)) },
                            leadingIcon = { Icon(Icons.Rounded.LockReset, contentDescription = null) },
                            visualTransformation = if (passwordVisible) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                    Icon(
                                        imageVector = if (passwordVisible) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                                        contentDescription = if (passwordVisible) {
                                            stringResource(R.string.auth_hide_password)
                                        } else {
                                            stringResource(R.string.auth_show_password)
                                        }
                                    )
                                }
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { submitForm() }),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            authViewModel.errorMessage?.let { err ->
                Spacer(modifier = Modifier.height(10.dp))
                Text(text = err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
            }

            Spacer(modifier = Modifier.height(20.dp))

            Button(
                onClick = { submitForm() },
                enabled = !isLoading,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                if (isLoading) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), color = MaterialTheme.colorScheme.onPrimary)
                } else {
                    Text(
                        if (isSignUp) stringResource(R.string.auth_create_account) else stringResource(R.string.auth_sign_in),
                        style = SplitUpType.CardTitle
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Google Sign-In Button (Material 3 Styled)
            OutlinedButton(
                onClick = {
                    coroutineScope.launch {
                        try {
                            val credentialManager = CredentialManager.create(context)

                            val googleIdOption = GetGoogleIdOption.Builder()
                                .setFilterByAuthorizedAccounts(false)
                                .setServerClientId(webClientId)
                                .setAutoSelectEnabled(false)
                                .build()

                            val request = GetCredentialRequest.Builder()
                                .addCredentialOption(googleIdOption)
                                .build()

                            val result = credentialManager.getCredential(context = context, request = request)
                            val credential = result.credential
                            if (credential is CustomCredential && credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                                val googleIdTokenCredential = GoogleIdTokenCredential.createFrom(credential.data)
                                authViewModel.signInWithGoogleToken(googleIdTokenCredential.idToken)
                            }
                        } catch (e: NoCredentialException) {
                            AppLog.w("AuthScreen", "Google sign-in: no credential available", e)
                            authViewModel.setCustomError(errorNoGoogle)
                        } catch (e: Exception) {
                            AppLog.e("AuthScreen", "Google sign-in failed", e)
                            authViewModel.setCustomError(errorGoogleNotSetup)
                        }
                    }
                },
                enabled = !isLoading,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.onSurface
                )
            ) {
                GoogleLogo(modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(10.dp))
                Text(stringResource(R.string.auth_sign_in_with_google), style = SplitUpType.RowTitleMedium)
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Guest Mode Button
            OutlinedButton(
                onClick = { authViewModel.enterGuestMode() },
                enabled = !isLoading,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Rounded.Explore, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.auth_guest), style = SplitUpType.RowTitleMedium)
            }

            Text(
                text = stringResource(R.string.auth_guest_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(12.dp))

            TextButton(
                onClick = {
                    isSignUp = !isSignUp
                    authViewModel.clearError()
                },
                enabled = !isLoading,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = if (isSignUp) stringResource(R.string.auth_switch_to_sign_in) else stringResource(R.string.auth_switch_to_sign_up),
                    style = SplitUpType.RowTitle,
                    color = MaterialTheme.colorScheme.primary
                )
            }


        }
    }
}

@Composable
fun EmailVerificationScreen(
    authViewModel: AuthViewModel,
    userEmail: String,
    onResend: () -> Unit,
    onCheckStatus: () -> Unit,
    onSignOut: () -> Unit,
    message: String? = null,
    isResending: Boolean = false
) {
    var showSignOutDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        authViewModel.startEmailVerificationPolling()
    }

    DisposableEffect(Unit) {
        onDispose {
            authViewModel.stopEmailVerificationPolling()
        }
    }

    if (showSignOutDialog) {
        AlertDialog(
            onDismissRequest = { showSignOutDialog = false },
            icon = { Icon(Icons.AutoMirrored.Rounded.ExitToApp, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            title = { Text(stringResource(R.string.auth_sign_out), fontWeight = FontWeight.Bold) },
            text = { Text(stringResource(R.string.auth_sign_out_confirm)) },
            confirmButton = {
                Button(
                    onClick = {
                        showSignOutDialog = false
                        onSignOut()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary)
                ) {
                    Text(stringResource(R.string.auth_sign_out))
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showSignOutDialog = false }) {
                    Text(stringResource(R.string.auth_cancel))
                }
            }
        )
    }

    Scaffold { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.tertiaryContainer,
                modifier = Modifier.size(80.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Rounded.MarkEmailUnread,
                        contentDescription = null,
                        modifier = Modifier.size(40.dp),
                        tint = MaterialTheme.colorScheme.tertiary
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            Text(
                text = stringResource(R.string.auth_verify_title),
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = stringResource(R.string.auth_verify_body, userEmail),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(32.dp))

            Button(
                onClick = onCheckStatus,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(stringResource(R.string.auth_verify_continue), style = SplitUpType.CardTitle)
            }

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedButton(
                onClick = onResend,
                enabled = !isResending,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                if (isResending) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), color = MaterialTheme.colorScheme.primary)
                } else {
                    Text(stringResource(R.string.auth_verify_resend))
                }
            }

            message?.let { msg ->
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = msg,
                    color = if (msg.contains("sent", ignoreCase = true)) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            TextButton(onClick = { showSignOutDialog = true }) {
                Text(stringResource(R.string.auth_sign_out_use_different))
            }
        }
    }
}
