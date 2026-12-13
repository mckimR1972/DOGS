package com.teamdogs.dogs.push

import com.teamdogs.dogs.localized
import android.content.Context
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.teamdogs.dogs.MainActivity
import com.teamdogs.dogs.R

class DogsMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {PushManager.get(this).sync()}
    override fun onMessageReceived(message: RemoteMessage) {
        PushNotifications.receive(this,message.data,FirebaseAuth.getInstance().currentUser?.uid)
    }
}
internal object PushNotifications {
    fun receive(context:Context,data:Map<String,String>,uid:String?,preferencesName:String="dogs_push") {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(PushManager.CHANNEL,localized("가족 소식", "Family updates"),NotificationManager.IMPORTANCE_DEFAULT))
        val p=PushEnvelope.parse(data) ?: return
        val prefs=context.getSharedPreferences(preferencesName,Context.MODE_PRIVATE)
        val now=System.currentTimeMillis()
        if(!p.canDisplay(uid,prefs.getString("uid",null),prefs.getString("group",null),prefs.getString("binding",null),
            prefs.getBoolean("enabled_${p.uid}",true),now))return
        if(p.kind=="todo_due" && !prefs.getBoolean("due_enabled_${p.uid}",true))return
        val manager=NotificationManagerCompat.from(context)
        if(!manager.areNotificationsEnabled())return
        val seenKey="seen_${p.uid}_${p.notificationId}"
        synchronized(PushNotifications) {
            // Logout/group changes use this same lock so a late callback cannot restore a cleared notification.
            if(!p.canDisplay(uid,prefs.getString("uid",null),prefs.getString("group",null),prefs.getString("binding",null),
                prefs.getBoolean("enabled_${p.uid}",true),System.currentTimeMillis()))return
            if(prefs.getLong(seenKey,0)>now)return
            val intent=Intent(context,MainActivity::class.java)
                .setData(Uri.parse("dogs://push/${p.uid}/${p.notificationId}"))
                .putExtra("push_uid",p.uid).putExtra("push_notification",p.notificationId)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            val pending=PendingIntent.getActivity(context,0,intent,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val shown=p.display()
            val builder=NotificationCompat.Builder(context,PushManager.CHANNEL)
                .setSmallIcon(R.drawable.ic_dogs_notification).setContentTitle(shown.title)
                .setContentText(shown.text)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setContentIntent(pending)
                .setAutoCancel(true).setOnlyAlertOnce(true)
            // Lock screens that hide sensitive content show only this title, never the ToDo text.
            shown.publicTitle?.let{builder.setPublicVersion(NotificationCompat.Builder(context,PushManager.CHANNEL)
                .setSmallIcon(R.drawable.ic_dogs_notification).setContentTitle(it).build())}
            val notification=builder.build()
            try {
                manager.notify("${p.uid}:${p.notificationId}",0,notification)
                val edit=prefs.edit().putLong(seenKey,p.expiresAt)
                prefs.all.filter{it.key.startsWith("seen_") && (it.value as? Long ?: 0)<=now}.keys.forEach{edit.remove(it)}
                edit.commit()
            }catch(_:SecurityException) {} // Permission may be revoked while constructing the notification.
        }
    }
}
