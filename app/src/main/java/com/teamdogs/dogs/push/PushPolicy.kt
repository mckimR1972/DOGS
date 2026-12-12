package com.teamdogs.dogs.push

import com.teamdogs.dogs.localized
private val pushId = Regex("[A-Za-z0-9_-]{1,128}")
data class PushTarget(val uid: String, val notificationId: String)
data class PushDisplay(val title: String, val text: String, val publicTitle: String?)
data class PushEnvelope(val uid: String, val notificationId: String, val groupId: String, val bindingId: String, val expiresAt: Long,
    val kind: String? = null, val text: String? = null) {
    companion object {
        fun parse(data: Map<String,String>): PushEnvelope? {
            val uid=data["recipient_uid"] ?: return null
            val nid=data["notification_id"] ?: return null
            val gid=data["group_id"] ?: return null
            val binding=data["binding_id"] ?: return null
            val expiry=data["expires_at"]?.toLongOrNull() ?: return null
            if(listOf(uid,nid,gid,binding).any{!pushId.matches(it)})return null
            // Optional display text exists only for time reminders; anything else falls back to the generic notice.
            val kind=data["kind"]?.takeIf{it=="todo_due"}
            val text=data["text"]?.trim()?.take(120)?.takeIf{kind!=null && it.isNotEmpty()}
            return PushEnvelope(uid,nid,gid,binding,expiry,if(text!=null)kind else null,text)
        }
    }
    fun canDisplay(currentUid: String?, savedUid: String?, currentGroup: String?, binding: String?, enabled: Boolean, now: Long): Boolean =
        enabled && uid==currentUid && uid==savedUid && groupId==currentGroup && bindingId==binding &&
            expiresAt>now && expiresAt<=now+720_000 // Allow up to two minutes of device clock skew.
}
fun PushEnvelope.display(): PushDisplay =
    if(kind=="todo_due" && text!=null) PushDisplay(localized("돌봄 할 시간이에요", "Time for care"),text,localized("돌봄 할 시간이에요", "Time for care"))
    else PushDisplay(localized("DOGS · 가족 소식", "DOGS · Family updates"),localized("새 돌봄 소식이 있어요. 앱에서 확인해 주세요.", "Open DOGS to see a new care update."),null)
fun pushTarget(uid: String?, nid: String?): PushTarget? =
    if(uid!=null && nid!=null && pushId.matches(uid) && pushId.matches(nid))PushTarget(uid,nid)else null
