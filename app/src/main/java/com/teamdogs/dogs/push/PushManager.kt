package com.teamdogs.dogs.push

import com.teamdogs.dogs.LocalizedMessage
import com.teamdogs.dogs.localized
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationManagerCompat
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.messaging.FirebaseMessaging
import com.teamdogs.dogs.group.awaitGroup
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.SecureRandom
import java.util.UUID

/** [retry]: registration is stuck, so the settings screen offers a manual retry next to the automatic one. */
data class PushSettingsState(val enabled: Boolean = true, val message: LocalizedMessage = LocalizedMessage("푸시 연결을 확인하고 있어요.", "Checking push connection…"), val retry: Boolean = false)
class PushManager private constructor(private val context: Context) {
    companion object {
        const val CHANNEL = "dogs_family"
        @Volatile private var instance: PushManager? = null
        fun get(context: Context): PushManager = instance ?: synchronized(this) {
            instance ?: PushManager(context.applicationContext).also { instance=it }
        }
    }
    private val prefs=context.getSharedPreferences("dogs_push",Context.MODE_PRIVATE)
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var job: Job?=null
    @Volatile private var signingOut=false
    private val mutable=MutableStateFlow(PushSettingsState())
    val state=mutable.asStateFlow()
    init {
        if(!prefs.contains("installation"))prefs.edit().putString("installation",UUID.randomUUID().toString())
            .putString("secret",ByteArray(32).also{SecureRandom().nextBytes(it)}.joinToString(""){"%02x".format(it)}).commit()
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL,localized("가족 소식", "Family updates"),NotificationManager.IMPORTANCE_DEFAULT))
    }
    private fun enabled(uid:String)=prefs.getBoolean("enabled_$uid",true)
    /** This device only: whether ToDo time alerts ("돌봄 할 시간이에요") pop up. The inbox keeps them either way. */
    fun timeAlertsEnabled(): Boolean = FirebaseAuth.getInstance().currentUser?.uid?.let { prefs.getBoolean("due_enabled_$it",true) } ?: true
    fun setTimeAlertsEnabled(value:Boolean) {
        val uid=FirebaseAuth.getInstance().currentUser?.uid ?: return
        prefs.edit().putBoolean("due_enabled_$uid",value).commit()
    }
    private fun nextRevision():Long = (prefs.getLong("revision",0)+1).also{prefs.edit().putLong("revision",it).commit()}
    private fun clearLocalBinding() {
        synchronized(PushNotifications) {
            prefs.edit().remove("uid").remove("binding").remove("group").commit()
            context.getSystemService(NotificationManager::class.java).cancelAll()
        }
    }
    @Synchronized fun updateGroup(uid:String,group:String?) {
        if(prefs.getString("uid",null)==uid) {
            synchronized(PushNotifications) {
                if(prefs.getString("group",null)!=group)context.getSystemService(NotificationManager::class.java).cancelAll()
                prefs.edit().putString("group",group).commit()
            }
        }
    }
    fun setEnabled(value:Boolean) {
        val uid=FirebaseAuth.getInstance().currentUser?.uid ?: return
        synchronized(PushNotifications) {
            prefs.edit().putBoolean("enabled_$uid",value).commit()
            if(!value)context.getSystemService(NotificationManager::class.java).cancelAll()
        }
        sync()
    }
    @Synchronized fun sync() {
        if(signingOut)return
        job?.cancel()
        val user=FirebaseAuth.getInstance().currentUser
        if(user==null || (!user.isEmailVerified && user.providerData.any{it.providerId=="password"})) {
            clearLocalBinding();return
        }
        val uid=user.uid
        if(prefs.getString("uid",null)!=uid) {
            clearLocalBinding()
            prefs.edit().putString("uid",uid).putString("binding",UUID.randomUUID().toString()).commit()
        }
        val binding=prefs.getString("binding",null) ?: return
        val wanted=enabled(uid)
        mutable.value=PushSettingsState(wanted,LocalizedMessage("푸시 설정을 연결하고 있어요.", "Connecting notifications…"))
        val revision=nextRevision()
        job=scope.launch {
            var attempt=0
            while(isActive && FirebaseAuth.getInstance().currentUser?.uid==uid && prefs.getString("binding",null)==binding) {
                try {
                    withTimeout(20_000) {
                        val token=FirebaseMessaging.getInstance().token.awaitGroup()
                        val allowed=NotificationManagerCompat.from(context).areNotificationsEnabled() &&
                            context.getSystemService(NotificationManager::class.java).getNotificationChannel(CHANNEL)?.importance!=NotificationManager.IMPORTANCE_NONE
                        FirebaseFunctions.getInstance("asia-northeast3").getHttpsCallable("registerPushDevice").call(mapOf(
                            "installationId" to prefs.getString("installation",null),"secret" to prefs.getString("secret",null),
                            "bindingId" to binding,"revision" to revision,"token" to token,"enabled" to (wanted&&allowed))).awaitGroup()
                        mutable.value=PushSettingsState(wanted,when{!wanted->LocalizedMessage("이 기기의 가족 소식 푸시를 껐어요. 알림함은 계속 사용할 수 있어요.", "Family alerts are off on this device. Your inbox is still available.")
                            !allowed->LocalizedMessage("휴대폰 설정에서 알림을 허용해 주세요.", "Allow notifications in device settings.")
                            else->LocalizedMessage("가족 소식을 휴대폰 알림으로 받을 수 있어요.", "Family alerts are on.")})
                    }
                    break
                } catch(e:TimeoutCancellationException) {
                    mutable.value=PushSettingsState(wanted,LocalizedMessage("푸시 연결이 지연되고 있어요. 연결되면 다시 등록해요.", "Connection delayed. We’ll register again when connected."),retry=true)
                } catch(e:CancellationException) {throw e}
                catch(_:Exception) {mutable.value=PushSettingsState(wanted,LocalizedMessage("푸시 등록을 다시 시도하고 있어요. 인터넷 연결을 확인해 주세요.", "Retrying registration. Check your connection."),retry=true)}
                delay(minOf(5_000L * (1L shl minOf(attempt++,4)),60_000L))
            }
        }
    }
    // Clear locally first: even an offline logout cannot display messages for the old binding.
    @Synchronized fun afterSignOut() {signingOut=false;sync()}
    suspend fun beforeSignOut() {
        val revision=synchronized(this) {
            signingOut=true
            job?.cancel()
            nextRevision().also {clearLocalBinding()}
        }
        try {withTimeout(4_000) {
            FirebaseFunctions.getInstance("asia-northeast3").getHttpsCallable("unregisterPushDevice").call(mapOf(
                "installationId" to prefs.getString("installation",null),"secret" to prefs.getString("secret",null),"revision" to revision)).awaitGroup()
        }} catch(_:TimeoutCancellationException) {} catch(e:CancellationException){throw e} catch(_:Exception) {}
    }
}
