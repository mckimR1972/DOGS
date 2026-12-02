package com.teamdogs.dogs
import android.app.NotificationManager
import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import com.teamdogs.dogs.push.*
import org.junit.*
import org.junit.Assert.*

// Isolated test AVD only: no Firebase session or real FCM send is required.
class PushNotificationTest {
 private val context=InstrumentationRegistry.getInstrumentation().targetContext
 private val prefs=context.getSharedPreferences("dogs_push_test",Context.MODE_PRIVATE)
 private val manager=context.getSystemService(NotificationManager::class.java)
 private fun receive(data:Map<String,String>,uid:String?)=PushNotifications.receive(context,data,uid,"dogs_push_test")
 private fun data(id:String="one")=mapOf("recipient_uid" to "push-test-user","notification_id" to id,
  "group_id" to "g","binding_id" to "b","expires_at" to (System.currentTimeMillis()+590000).toString())
 @Before fun setup(){manager.cancelAll();prefs.edit().clear().putString("uid","push-test-user").putString("group","g").putString("binding","b").commit()}
 @After fun cleanup(){manager.cancelAll();prefs.edit().clear().commit()}
 private fun awaitCount(count:Int) {val end=System.currentTimeMillis()+3000;while(System.currentTimeMillis()<end && manager.activeNotifications.size!=count)Thread.sleep(50);assertEquals(count,manager.activeNotifications.size)}
 @Test fun duplicateMessageHasOneNotificationAndClickTarget() {
  val payload=data();receive(payload,"push-test-user");receive(payload,"push-test-user");awaitCount(1)
  val n=manager.activeNotifications.single().notification
  assertNotNull(n.contentIntent);assertEquals("DOGS · 가족 소식",n.extras.getString("android.title"))
  assertEquals("새 돌봄 소식이 있어요. 앱에서 확인해 주세요.",n.extras.getString("android.text"))
 }
 @Test fun differentNoticesDoNotOverwriteEachOther() {
  receive(data("one"),"push-test-user");receive(data("two"),"push-test-user");awaitCount(2)
  assertNotEquals(manager.activeNotifications[0].notification.contentIntent,manager.activeNotifications[1].notification.contentIntent)
 }
 @Test fun loggedOutSwitchedGroupExpiredAndDisabledMessagesDoNotDisplay() {
  receive(data(),null);receive(data(),"someone-else")
  receive(data()+mapOf("group_id" to "other"),"push-test-user")
  receive(data()+mapOf("expires_at" to "1"),"push-test-user")
  prefs.edit().putBoolean("enabled_push-test-user",false).commit()
  receive(data(),"push-test-user");awaitCount(0)
 }
}
