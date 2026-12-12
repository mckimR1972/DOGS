package com.teamdogs.dogs.ui.auth

import androidx.compose.ui.res.stringResource
import com.teamdogs.dogs.R
import com.teamdogs.dogs.localized
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.teamdogs.dogs.auth.*
import com.teamdogs.dogs.ui.components.*
import com.teamdogs.dogs.ui.theme.DOGSTheme
import com.teamdogs.dogs.ui.theme.DogsTheme

@Composable
fun LoginScreen(
    state: AuthUiState,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit,
    onPreview: (() -> Unit)? = null,
    onNavigate: (AuthPage) -> Unit = {},
    onEmailSignIn: (String, String) -> Unit = { _, _ -> },
    onSignUp: (String, String, String, String) -> Unit = { _, _, _, _ -> },
    onResetPassword: (String) -> Unit = {},
    onResendVerification: () -> Unit = {},
    onCheckVerification: () -> Unit = {},
    onContinueAfterSignup: () -> Unit = {},
) {
    val verify = state.pendingEmail != null
    val login = !verify && state.user == null && state.page == AuthPage.LOGIN
    val subPage = !verify && !state.signupComplete && state.user == null && state.page != AuthPage.LOGIN
    BackHandler(enabled = state.isLoading || subPage) {
        if (!state.isLoading) onNavigate(AuthPage.LOGIN)
    }
    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).imePadding(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = if (login) 1000.dp else 480.dp).fillMaxSize()) {
                if (subPage) BackTopBar(if (state.page == AuthPage.SIGN_UP) stringResource(R.string.dogs_sign_up) else stringResource(R.string.dogs_forgot_password_611),
                    onBack = { onNavigate(AuthPage.LOGIN) }, enabled = !state.isLoading)
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                        .padding(start = 24.dp, end = 24.dp, top = if (subPage) 4.dp else 24.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    when {
                        verify -> VerificationContent(state, onSignOut, onResendVerification, onCheckVerification)
                        state.signupComplete && state.user != null -> SignupCompleteContent(state, onContinueAfterSignup)
                        state.user != null -> {
                            Headline(stringResource(R.string.dogs_signed_in), localized("${state.user.name}님, 반가워요!", "Welcome, ${state.user.name}!"))
                            Text(state.user.email, style = MaterialTheme.typography.bodyMedium)
                            PrimaryButton(stringResource(R.string.dogs_sign_out), onSignOut, Modifier.fillMaxWidth(), enabled = !state.isLoading)
                        }
                        else -> key(state.page) {
                            when (state.page) {
                                AuthPage.LOGIN -> LoginContent(state, onSignIn, onEmailSignIn, onNavigate, onPreview)
                                AuthPage.SIGN_UP -> SignUpContent(state, onSignUp)
                                AuthPage.RESET_PASSWORD -> ResetContent(state, onNavigate, onResetPassword)
                            }
                        }
                    }
                    if (!login) AuthFeedback(state)
                }
            }
        }
    }
}

@Composable
private fun AuthFeedback(state: AuthUiState) {
    if (state.isLoading) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            Text(localized("처리 중이에요…", "Working…"), style = MaterialTheme.typography.bodySmall)
        }
    }
    state.message?.text()?.let {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(DogsIcons.Info, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.testTag("authError"))
        }
    }
    state.notice?.text()?.let {
        Banner(attention = false, icon = DogsIcons.Check) {
            Text(it, Modifier.testTag("authNotice"), style = MaterialTheme.typography.bodyMedium,
                color = DogsTheme.colors.onDoneContainer)
        }
    }
}

@Composable
private fun Headline(title: String, body: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.headlineMedium)
        if (body != null) Text(body, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp, lineHeight = 23.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LoginContent(state: AuthUiState, google: () -> Unit, emailLogin: (String, String) -> Unit,
                         navigate: (AuthPage) -> Unit, preview: (() -> Unit)?) {
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        val gap = 32.dp
        val wide = maxWidth >= 610.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        val contentWidth = if (wide) maxWidth else maxWidth.coerceAtMost(432.dp)
        val coverWidth = if (wide) (contentWidth - gap) * .45f else contentWidth
        // Round down slightly so the columns still fit after independent pixel rounding.
        val formWidth = if (wide) contentWidth - coverWidth - gap - 1.dp else contentWidth
        FlowRow(
            modifier = Modifier.width(contentWidth),
            maxItemsInEachRow = if (wide) 2 else 1,
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Column(Modifier.width(coverWidth).testTag("loginCover")) {
                Text("dogs", style = MaterialTheme.typography.displaySmall)
                Spacer(Modifier.height(if (wide) 32.dp else 8.dp))
                RailMotif(Modifier.widthIn(max = 320.dp).fillMaxWidth(), filled = 3)
                Spacer(Modifier.height(if (wide) 24.dp else 8.dp))
                Headline(stringResource(R.string.dogs_meals_and_walks_nall_in_one_place), stringResource(R.string.dogs_see_what_your_family_has_done_today))
            }
            Column(Modifier.width(formWidth).testTag("loginForm"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                LoginForm(state, google, emailLogin, navigate, preview)
                AuthFeedback(state)
            }
        }
    }
}

@Composable
private fun LoginForm(state: AuthUiState, google: () -> Unit, emailLogin: (String, String) -> Unit,
                      navigate: (AuthPage) -> Unit, preview: (() -> Unit)?) {
    var email by rememberSaveable { mutableStateOf("") }
    // Passwords are deliberately not saved into instance state, preferences, or Firestore.
    var password by remember { mutableStateOf("") }
    DogsTextField(stringResource(R.string.dogs_email), email, { email = it }, fieldModifier = Modifier.testTag("loginEmail"),
        enabled = !state.isLoading, email = true)
    DogsTextField(stringResource(R.string.dogs_password), password, { password = it }, fieldModifier = Modifier.testTag("loginPassword"),
        enabled = !state.isLoading, password = true)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        TextLink(stringResource(R.string.dogs_forgot_password), { navigate(AuthPage.RESET_PASSWORD) }, enabled = !state.isLoading)
    }
    PrimaryButton(stringResource(R.string.dogs_sign_in), { emailLogin(email, password) }, Modifier.fillMaxWidth(),
        enabled = !state.isLoading && AuthValidation.email(email) && password.isNotEmpty())
    SecondaryButton(stringResource(R.string.dogs_sign_in_with_google), google, Modifier.fillMaxWidth(), enabled = !state.isLoading)
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center) {
        Text(stringResource(R.string.dogs_new_here), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = { navigate(AuthPage.SIGN_UP) }, enabled = !state.isLoading, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.dogs_sign_up), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
        }
    }
    if (preview != null) TextLink(stringResource(R.string.dogs_try_the_demo), preview, Modifier.fillMaxWidth(), enabled = !state.isLoading)
}

@Composable
private fun SignUpContent(state: AuthUiState, submit: (String, String, String, String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var attempted by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val validationError = AuthValidation.registrationError(name, email, password, confirmation)
    StepLabel(1, stringResource(R.string.dogs_your_details))
    DogsTextField(stringResource(R.string.dogs_name), name, { name = it }, fieldModifier = Modifier.testTag("signupName"), enabled = !state.isLoading,
        isError = attempted && name.trim().length !in 1..20, helper = stringResource(R.string.dogs_this_is_how_others_see_you))
    DogsTextField(stringResource(R.string.dogs_email), email, { email = it }, fieldModifier = Modifier.testTag("signupEmail"), enabled = !state.isLoading,
        email = true, isError = attempted && !AuthValidation.email(email))
    val weak = password.isNotEmpty() && !AuthValidation.password(password)
    DogsTextField(stringResource(R.string.dogs_password), password, { password = it }, fieldModifier = Modifier.testTag("signupPassword"),
        enabled = !state.isLoading, password = true, isError = (attempted && !AuthValidation.password(password)) || weak)
    PasswordRules(password)
    val mismatch = confirmation.isNotEmpty() && confirmation != password
    DogsTextField(stringResource(R.string.dogs_confirm_password), confirmation, { confirmation = it }, fieldModifier = Modifier.testTag("signupConfirmation"),
        enabled = !state.isLoading, password = true, error = if (mismatch) stringResource(R.string.dogs_passwords_don_t_match) else null)
    Text(stringResource(R.string.dogs_we_ll_email_you_a_verification_link),
        style = MaterialTheme.typography.bodySmall, color = DogsTheme.colors.textTertiary)
    if (attempted && validationError != null) {
        Text(validationError.text(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.testTag("signupValidationError"))
    }
    PrimaryButton(if (state.isLoading) stringResource(R.string.dogs_sending_628) else stringResource(R.string.dogs_send_email), {
        attempted = true
        focusManager.clearFocus()
        if (validationError == null) submit(name, email, password, confirmation)
    }, Modifier.fillMaxWidth(), enabled = !state.isLoading)
}

@Composable
private fun PasswordRules(password: String) {
    val rules = listOf(
        stringResource(R.string.dogs_8_characters) to (password.length in 8..128),
        stringResource(R.string.dogs_number) to password.any { it.isDigit() },
        stringResource(R.string.dogs_symbol) to password.any { !it.isLetterOrDigit() && !it.isWhitespace() },
        stringResource(R.string.dogs_no_spaces) to (password.isNotEmpty() && password.none { it.isWhitespace() }),
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        rules.forEach { (label, ok) ->
            val color = if (ok) DogsTheme.colors.done else DogsTheme.colors.textTertiary
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(DogsIcons.Check, null, Modifier.size(14.dp), tint = color)
                Text(label, style = MaterialTheme.typography.labelMedium, color = color)
            }
        }
    }
}

@Composable
private fun ResetContent(state: AuthUiState, navigate: (AuthPage) -> Unit, reset: (String) -> Unit) {
    var email by rememberSaveable { mutableStateOf("") }
    Headline(stringResource(R.string.dogs_reset_password), stringResource(R.string.dogs_we_ll_email_a_reset_link_set))
    DogsTextField(stringResource(R.string.dogs_email), email, { email = it }, fieldModifier = Modifier.testTag("resetEmail"),
        enabled = !state.isLoading, email = true)
    PrimaryButton(if (state.resetCooldown > 0) localized("${state.resetCooldown}초 후 다시 보내기", "Resend in ${state.resetCooldown}s") else stringResource(R.string.dogs_send_reset_link),
        { reset(email) }, Modifier.fillMaxWidth(),
        enabled = !state.isLoading && state.resetCooldown == 0 && AuthValidation.email(email))
    TextLink(stringResource(R.string.dogs_back_to_sign_in), { navigate(AuthPage.LOGIN) }, Modifier.fillMaxWidth(), enabled = !state.isLoading)
}

@Composable
private fun VerificationContent(state: AuthUiState, signOut: () -> Unit, resend: () -> Unit, check: () -> Unit) {
    Spacer(Modifier.height(24.dp))
    StepLabel(2, stringResource(R.string.dogs_email_verification))
    Headline(stringResource(R.string.dogs_verify_your_email))
    Text(state.pendingEmail.orEmpty(), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
    Text(stringResource(R.string.dogs_open_the_link_in_your_email_then),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    PrimaryButton(stringResource(R.string.dogs_check_status), check, Modifier.fillMaxWidth(), enabled = !state.isLoading)
    SecondaryButton(if (state.verificationCooldown > 0) localized("${state.verificationCooldown}초 후 다시 보내기", "Resend in ${state.verificationCooldown}s") else stringResource(R.string.dogs_resend_email),
        resend, Modifier.fillMaxWidth(), enabled = !state.isLoading && state.verificationCooldown == 0)
    Text(stringResource(R.string.dogs_check_your_spam_folder_if_you_don), style = MaterialTheme.typography.bodySmall, color = DogsTheme.colors.textTertiary)
    TextLink(stringResource(R.string.dogs_use_another_account), signOut, Modifier.fillMaxWidth(), enabled = !state.isLoading)
}

@Composable
private fun SignupCompleteContent(state: AuthUiState, continueToApp: () -> Unit) {
    Spacer(Modifier.height(24.dp))
    RailMotif(Modifier.width(200.dp), filled = 5)
    StepLabel(3, stringResource(R.string.dogs_all_set))
    Headline(stringResource(R.string.dogs_account_created), stringResource(R.string.dogs_email_verified_welcome_to_dogs))
    Text(state.user?.email.orEmpty(), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
    Text(stringResource(R.string.dogs_set_up_your_profile_and_add_your),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    PrimaryButton(stringResource(R.string.dogs_get_started), continueToApp, Modifier.fillMaxWidth(), enabled = !state.isLoading)
}

@Composable
private fun StepLabel(number: Int, title: String) {
    Text(localized("$number / 3 · $title", "Step $number of 3: $title"), style = MaterialTheme.typography.labelLarge, color = DogsTheme.colors.textTertiary)
}

@Preview(showBackground = true)
@Composable
private fun LoginPreview() { DOGSTheme { LoginScreen(AuthUiState(), {}, {}) } }

@Preview(showBackground = true)
@Composable
private fun SignUpPreview() { DOGSTheme { LoginScreen(AuthUiState(page = AuthPage.SIGN_UP), {}, {}) } }
