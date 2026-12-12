package com.teamdogs.dogs.group

import com.teamdogs.dogs.localized
import com.google.firebase.Timestamp
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

// Firestore field names deliberately match the team's logical model.
data class User(val id: String = "", val email: String = "", val name: String = "", val profile_img: String = "",
    val active_group_id: String? = null, val schema_version: Long = 2)
data class Group(val id: String = "", val name: String = "", val leader_id: String = "", val invite_code: String? = null,
    val timezone: String = "Asia/Seoul", val created_at: Timestamp? = null)
data class GroupMember(val group_id: String = "", val user_id: String = "", val role: String = "member", val joined_at: Timestamp? = null, val display_name: String = "",
    val photo: String = "")
data class Dog(val id: String = "", val group_id: String = "", val name: String = "", val breed: String = "",
    val birth: String? = null, val weight: Double? = null, val photo: String = "")
data class RepeatRule(val frequency: String = "daily", val weekdays: List<Int> = emptyList())
data class Todo(val id: String = "", val group_id: String = "", val dog_id: String? = null, val title: String = "",
    val repeat_rule: RepeatRule = RepeatRule(), val due_at: String = "", val created_by: String = "", val note: String = "")
data class TodoLog(val id: String = "", val todo_id: String = "", val done_by: String = "", val done_at: Timestamp? = null,
    val occurrence_day: String = "", val title: String = "", val dog_id: String? = null)
data class ChangeRequest(val id: String = "", val todo_id: String = "", val proposer_id: String = "",
    val payload: Map<String, Any?> = emptyMap(), val status: String = "pending",
    val base: Map<String, Any?> = emptyMap(), val reason: String = "", val created_at: Timestamp? = null,
    val resolved_by: String? = null, val resolved_at: Timestamp? = null, val resolution: String = "", val decision: String = "")
data class CareRequest(val id: String = "", val group_id: String = "", val from_user_id: String = "", val to_user_id: String = "",
    val content: String = "", val status: String = "pending", val todo_id: String? = null,
    val occurrence_day: String = "", val todo_title: String = "", val todo_time: String = "",
    val created_at: Timestamp? = null, val responded_at: Timestamp? = null, val responded_by: String? = null,
    val from_joined_at: Timestamp? = null, val to_joined_at: Timestamp? = null, val resolution: String = "", val decision: String = "")
data class Photo(val id: String = "", val group_id: String = "", val dog_id: String? = null, val uploader_id: String = "",
    val url: String = "", val created_at: Timestamp? = null, val storage_path: String = "", val status: String = "uploading", val thumbnail_path: String = "",
    val updated_at: Timestamp? = null, val cleanup_at: Timestamp? = null, val size_bytes: Long? = null)
data class Notification(val id: String = "", val user_id: String = "", val type: String = "", val ref_id: String = "",
    @get:com.google.firebase.firestore.PropertyName("is_read") val is_read: Boolean = false, val created_at: Timestamp? = null,
    val group_id: String = "", val title: String = "", val body: String = "", val occurrence_day: String = "")
data class GroupSnapshot(val user: User, val group: Group, val members: List<GroupMember>, val dogs: List<Dog>,
    val todos: List<Todo>, val logs: List<TodoLog>, val day: String, val formerMembers: List<FormerGroupMember> = emptyList(), val changes: List<ChangeRequest> = emptyList())

fun stableId(value: String): String = UUID.nameUUIDFromBytes(value.toByteArray(Charsets.UTF_8)).toString()
fun Todo.isDue(day: LocalDate): Boolean = repeat_rule.frequency == "daily" ||
    (repeat_rule.frequency == "weekly" && day.dayOfWeek.value in repeat_rule.weekdays)
fun Group.today(): String = LocalDate.now(ZoneId.of(timezone)).toString()
fun logId(todoId: String, day: String) = "${todoId}_$day"

// A manual record is an event, not a repeating Todo.
data class CareRecord(val id: String = "", val group_id: String = "", val title: String = "",
    val dog_id: String? = null, val done_by: String = "", val done_at: Timestamp? = null,
    val created_at: Timestamp? = null)
data class CareHistoryItem(val id: String, val title: String, val dogId: String?, val actor: String,
    val performedAt: Timestamp, val day: String, val todoId: String? = null)
fun validOptionalTime(value: String) = value.isEmpty() || Regex("([01][0-9]|2[0-3]):[0-5][0-9]").matches(value)

data class FormerGroupMember(val user_id: String = "", val display_name: String = "", val left_at: Timestamp? = null)

fun GroupSnapshot.memberName(uid: String): String = if (uid == user.id) user.name else
    members.firstOrNull { it.user_id == uid }?.display_name?.takeIf { it.isNotBlank() } ?:
    formerMembers.firstOrNull { it.user_id == uid }?.display_name?.takeIf { it.isNotBlank() } ?: localized("가족 구성원", "Family member")

/** Text shown when a "돌봄 할 시간이에요" alert is opened: says whether that occurrence is already done. */
fun dueNoticeText(todo: Todo?, log: TodoLog?, day: String, doneBy: String?, doneAt: String?, today: String? = null): String {
    val title = todo?.title ?: log?.title?.takeIf { it.isNotBlank() }
    if (log != null) return listOfNotNull(localized("이미 완료됐어요", "Already done"), title, when {
        doneBy != null && doneAt != null -> localized("${doneBy}님이 ${doneAt}에 완료했어요", "Done by ${doneBy} at ${doneAt}")
        doneBy != null -> localized("${doneBy}님이 완료했어요", "Done by ${doneBy}")
        doneAt != null -> localized("${doneAt}에 완료했어요", "Done at ${doneAt}")
        else -> null
    }).joinToString("\n")
    if (todo == null) return localized("이미 삭제된 일정이에요.", "This schedule was deleted.")
    return listOf(localized("돌봄 할 시간이에요", "Time for care"), todo.title, listOf(friendlyDay(day, today), todo.due_at).filter { it.isNotBlank() }.joinToString(" "), todo.note)
        .filter { it.isNotBlank() }.joinToString("\n")
}
fun doneTime(at: Timestamp, timezone: String): String = at.toDate().toInstant().atZone(ZoneId.of(timezone))
    .toLocalTime().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
