package com.teamdogs.dogs

import com.teamdogs.dogs.push.*
import androidx.compose.runtime.LaunchedEffect
import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.teamdogs.dogs.prototype.PrototypeApp
import com.teamdogs.dogs.group.GroupApp
import android.content.MutableContextWrapper
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.ClearCredentialException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import com.teamdogs.dogs.auth.AuthViewModel
import com.teamdogs.dogs.ui.auth.LoginScreen
import com.teamdogs.dogs.ui.auth.LanguageDialog
import com.teamdogs.dogs.ui.theme.DOGSTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(base: android.content.Context) {
        super.attachBaseContext(AppLanguage.wrap(base))
    }

    private lateinit var authViewModel: AuthViewModel
    private lateinit var credentialManager: CredentialManager

    private var pushTarget by mutableStateOf<PushTarget?>(null)
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pushTarget = pushTarget(intent.getStringExtra("push_uid"),intent.getStringExtra("push_notification"))
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("push_uid",pushTarget?.uid)
        outState.putString("push_notification",pushTarget?.notificationId)
        super.onSaveInstanceState(outState)
    }
    private var notificationsEnabled by mutableStateOf(false)
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        refreshNotificationStatus()
        if (!it) Toast.makeText(this, localized("알림 없이도 앱을 사용할 수 있어요.", "You can use DOGS without notifications."), Toast.LENGTH_SHORT).show()
    }

    override fun onResume() {
        super.onResume()
        refreshNotificationStatus()
        if (::authViewModel.isInitialized) authViewModel.checkVerification(automatic = true)
    }

    private fun refreshNotificationStatus() {
        notificationsEnabled = NotificationManagerCompat.from(this).areNotificationsEnabled()
        PushManager.get(this).sync()
    }

    private fun requestNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            val prefs = getSharedPreferences("notification_permission", MODE_PRIVATE)
            if (prefs.getBoolean("asked", false) && !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
                startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
            } else {
                prefs.edit().putBoolean("asked", true).apply()
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        } else {
            startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        }
    }

    private fun sendTestNotification() {
        refreshNotificationStatus()
        if (!notificationsEnabled) {
            Toast.makeText(this, localized("알림 허용 후 테스트 알림을 다시 눌러 주세요.", "Allow notifications and try again."), Toast.LENGTH_SHORT).show()
            requestNotifications()
            return
        }
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("dogs_care_test", localized("돌봄 테스트", "Test alert"), NotificationManager.IMPORTANCE_DEFAULT))
        val notification = NotificationCompat.Builder(this, "dogs_care_test")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(localized("DOGS · 돌봄 알림", "DOGS: Care reminder"))
            .setContentText(localized("알림이 잘 도착했어요. 함께 돌보는 하루를 시작해 보세요.", "Notifications are working. You’re ready to share care."))
            .setAutoCancel(true).build()
        try { manager.notify(1001, notification) }
        catch (_: SecurityException) { refreshNotificationStatus() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.Theme_DOGS)
        super.onCreate(savedInstanceState)
        pushTarget = if(savedInstanceState!=null)pushTarget(savedInstanceState.getString("push_uid"),savedInstanceState.getString("push_notification"))
            else pushTarget(intent.getStringExtra("push_uid"),intent.getStringExtra("push_notification"))
        authViewModel = ViewModelProvider(this)[AuthViewModel::class.java]
        credentialManager = CredentialManager.create(applicationContext)
        enableEdgeToEdge()
        // The demo never uses the account, so it always starts like a fresh install.
        val demoLaunch = BuildConfig.DEBUG && intent.getBooleanExtra("preview", false)
        val signedIn = !demoLaunch && (authViewModel.state.user != null || authViewModel.state.pendingEmail != null)
        val needsLanguage = AppLanguage.needsPrompt(this, signedIn)
        setContent {
            DOGSTheme {
                if (needsLanguage) {
                    LanguageDialog(onBack = ::finish) { english ->
                        AppLanguage.select(this@MainActivity, english)
                        recreate()
                    }
                    return@DOGSTheme
                }
                var preview by rememberSaveable { mutableStateOf(BuildConfig.DEBUG && intent.getBooleanExtra("preview", false)) }
                val user = authViewModel.state.user
                LaunchedEffect(user?.uid) {PushManager.get(applicationContext).sync()}
                if (preview || (user != null && !authViewModel.state.isLoading && !authViewModel.state.signupComplete)) {
                    val accountKey = if (preview) "demo" else "user_${user!!.uid}"
                    key(accountKey) {
                        if (preview) PrototypeApp(accountKey, true, "", notificationsEnabled,
                            onRequestNotifications = ::requestNotifications,
                            onTestNotification = ::sendTestNotification, onExit = { preview = false })
                        else GroupApp(user!!, notificationsEnabled,
                            onRequestNotifications = ::requestNotifications,
                            onTestNotification = ::sendTestNotification, onExit = ::signOut,
                            pendingPush = pushTarget, onPushConsumed = {pushTarget=null})
                    }
                } else {
                    LoginScreen(authViewModel.state, ::signIn, ::signOut,
                        onPreview = if (BuildConfig.DEBUG) ({ preview = true }) else null,
                        onNavigate = authViewModel::navigate,
                        onEmailSignIn = authViewModel::signInWithEmail,
                        onSignUp = authViewModel::signUp,
                        onResetPassword = authViewModel::resetPassword,
                        onResendVerification = authViewModel::resendVerification,
                        onCheckVerification = { authViewModel.checkVerification() },
                        onContinueAfterSignup = authViewModel::continueAfterSignup)
                }
            }
        }
    }

    private fun signIn() {
        if (!authViewModel.beginAction()) return
        lifecycleScope.launch {
            try {
                val option = GetSignInWithGoogleOption.Builder(
                    serverClientId = getString(R.string.default_web_client_id),
                ).build()
                val request = GetCredentialRequest.Builder()
                    .addCredentialOption(option)
                    .build()
                val result = credentialManager.getCredential(
                    context = MutableContextWrapper(this@MainActivity),
                    request = request,
                )
                val credential = result.credential
                if (credential is CustomCredential &&
                    credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
                ) {
                    val googleCredential = GoogleIdTokenCredential.createFrom(credential.data)
                    authViewModel.signInWithGoogle(googleCredential.idToken)
                } else {
                    authViewModel.finishAction(LocalizedMessage("지원하지 않는 로그인 응답입니다. 다시 시도해 주세요.", "Unsupported sign-in response. Try again."))
                }
            } catch (_: GetCredentialCancellationException) {
                // Google reports an app whose signing SHA-1 is not registered as a cancellation too.
                authViewModel.finishAction(
                    if (BuildConfig.DEBUG) LocalizedMessage(
                        "로그인이 취소됐어요. 다시 눌러 주세요.\n(개발용) 직접 취소하지 않았다면 Firebase에 이 PC의 SHA-1이 등록돼 있는지 확인해 주세요.",
                        "Sign-in was canceled. Try again.\n(Dev) If you didn't cancel, check that this PC's SHA-1 is registered in Firebase.",
                    ) else LocalizedMessage("로그인이 취소됐어요. 준비되면 다시 눌러 주세요.", "Sign-in was canceled. Try again when ready."),
                )
            } catch (_: NoCredentialException) {
                authViewModel.finishAction(LocalizedMessage("기기에 Google 계정을 추가한 뒤 다시 시도해 주세요.", "Add a Google account to this device and try again."))
            } catch (_: GoogleIdTokenParsingException) {
                authViewModel.finishAction(LocalizedMessage("Google 로그인 정보를 읽지 못했어요. 다시 시도해 주세요.", "Could not read your Google sign-in details. Try again."))
            } catch (_: GetCredentialException) {
                // The SHA-1 hint is something only a developer can act on, so it stays out of release builds.
                authViewModel.finishAction(
                    if (BuildConfig.DEBUG) LocalizedMessage(
                        "Google 로그인 창을 열지 못했어요. 인터넷 연결과 Google Play 서비스를 확인한 뒤 다시 시도해 주세요.\n(개발용) Firebase의 SHA-1 설정도 확인해 주세요.",
                        "Could not open Google sign-in. Check your connection and Google Play services, then try again.\n(Dev) Check the Firebase SHA-1 configuration.",
                    ) else LocalizedMessage(
                        "Google 로그인 창을 열지 못했어요. 인터넷 연결과 Google Play 서비스를 확인한 뒤 다시 시도해 주세요.",
                        "Could not open Google sign-in. Check your connection and Google Play services, then try again.",
                    ),
                )
            } catch (error: CancellationException) {
                authViewModel.finishAction()
                throw error
            } catch (_: Exception) {
                authViewModel.finishAction(LocalizedMessage("로그인을 시작하지 못했어요. 앱을 다시 열고 시도해 주세요.", "Could not start sign-in. Reopen the app and try again."))
            }
        }
    }

    private fun signOut() {
        if (!authViewModel.beginAction()) return
        lifecycleScope.launch {
            try {PushManager.get(applicationContext).beforeSignOut()}
            finally {authViewModel.signOut();PushManager.get(applicationContext).afterSignOut()}
            try {
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
                authViewModel.finishAction()
            } catch (_: ClearCredentialException) {
                authViewModel.finishAction(LocalizedMessage("로그아웃됐어요. 다음 로그인에서 계정을 다시 확인해 주세요.", "Signed out. Check your account next time you sign in."))
            } catch (error: CancellationException) {
                authViewModel.finishAction()
                throw error
            }
        }
    }
}
