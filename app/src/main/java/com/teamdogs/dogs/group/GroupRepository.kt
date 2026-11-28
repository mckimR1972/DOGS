package com.teamdogs.dogs.group

import com.google.android.gms.tasks.Task
import com.google.firebase.firestore.*
import com.google.firebase.functions.FirebaseFunctions
import com.teamdogs.dogs.auth.SignedInUser
import com.teamdogs.dogs.prototype.*
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.flow.*
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

interface TodoRepository {
    suspend fun saveTodo(todo: Todo)
    suspend fun updateTodo(todo: Todo)
    suspend fun deleteTodo(groupId: String, todoId: String)
}

data class LiveValue<T>(val value: T, val fromCache: Boolean)
data class GroupUpdate(val snapshot: GroupSnapshot?, val fromCache: Boolean = false, val loading: Boolean = false,
    val groupId: String? = snapshot?.group?.id)

interface GroupLiveRepository {
    fun observe(): Flow<GroupUpdate>
    suspend fun saveSetup(state: CareState): GroupSnapshot
    suspend fun saveDog(dog: Dog)
    suspend fun setCompleted(groupId: String, todoId: String, day: String, completed: Boolean)
}
interface CareHistoryRepository {
    fun observeCareHistory(groupId: String, day: String, timezone: String): Flow<LiveValue<List<CareHistoryItem>>>
    suspend fun saveCareRecord(record: CareRecord)
    suspend fun deleteCareRecord(groupId: String, id: String)
    suspend fun setCompleted(groupId: String, todoId: String, day: String, completed: Boolean)
}
interface GroupRepository : TodoRepository, GroupLiveRepository, CareHistoryRepository {
    suspend fun load(): GroupSnapshot?
    suspend fun updateUser(user: User)
    suspend fun submitChange(groupId: String, request: ChangeRequest)
    suspend fun sendRequest(request: CareRequest)
    suspend fun respondRequest(groupId: String, requestId: String, accepted: Boolean)
    suspend fun notifications(): List<Notification>
    suspend fun markNotificationRead(id: String)
    suspend fun careHistory(groupId: String, day: String, timezone: String): List<CareHistoryItem>
}

class FirestoreGroupRepository(private val account: SignedInUser,
    private val db: FirebaseFirestore = FirebaseFirestore.getInstance(),
    private val functions: FirebaseFunctions = FirebaseFunctions.getInstance(db.app, "asia-northeast3")) : GroupRepository {
    private val userRef get() = db.document("users/${account.uid}")
    private fun groupRef(id: String) = db.document("groups/$id")

    override fun observe(): Flow<GroupUpdate> = observeGroup(db, account.uid)
    override fun observeCareHistory(groupId: String, day: String, timezone: String) =
        observeHistory(db, groupId, day, timezone)

    override suspend fun load(): GroupSnapshot? {
        val userDoc = userRef.get(Source.SERVER).awaitGroup()
        if (userDoc.exists()) {
            val user = userDoc.toObject(User::class.java) ?: error("사용자 정보를 읽지 못했어요.")
            check(user.schema_version == 2L) { "지원하지 않는 사용자 데이터 버전이에요." }
            return user.active_group_id?.let { readGroup(user, it) }
        }
        return null
    }

    private suspend fun readGroup(user: User, gid: String): GroupSnapshot {
        val ref = groupRef(gid)
        val group = ref.get(Source.SERVER).awaitGroup().toObject(Group::class.java) ?: error("그룹을 찾을 수 없어요.")
        val members = ref.collection("members").get(Source.SERVER).awaitGroup().toObjects(GroupMember::class.java)
        check(members.any { it.user_id == account.uid }) { "그룹에 속해 있지 않아요." }
        val dogs = ref.collection("dogs").get(Source.SERVER).awaitGroup().toObjects(Dog::class.java)
        val todos = ref.collection("todos").get(Source.SERVER).awaitGroup().toObjects(Todo::class.java)
        val formerMembers = ref.collection("formerMembers").get(Source.SERVER).awaitGroup().toObjects(FormerGroupMember::class.java)
        val day = group.today()
        val logs = ref.collection("todoLogs").whereEqualTo("occurrence_day", day).get(Source.SERVER).awaitGroup().toObjects(TodoLog::class.java)
        val changes = ref.collection("changeRequests").get(Source.SERVER).awaitGroup().toObjects(ChangeRequest::class.java)
        return GroupSnapshot(user, group, members, dogs.sortedBy { it.id }, todos, logs, day, formerMembers, changes)
    }

    override suspend fun saveSetup(state: CareState): GroupSnapshot {
        validateGroupSetup(state)
        val data = mapOf("name" to state.nickname, "groupName" to state.groupName,
            "pets" to state.pets.map { mapOf("id" to it.id, "name" to it.name) },
            "tasks" to state.tasks.map { mapOf("id" to it.id, "petId" to it.petId, "title" to it.title, "time" to it.time, "note" to it.note) })
        functions.getHttpsCallable("createCareGroup").call(data).awaitGroup()
        return load() ?: error("그룹 저장 후 다시 확인해 주세요.")
    }

    override suspend fun updateUser(user: User) {
        require(user.id == account.uid && user.name.isNotBlank() && user.name.length <= 20)
        userRef.update(mapOf("name" to user.name, "profile_img" to user.profile_img)).awaitGroup()
    }
    override suspend fun submitChange(groupId: String, request: ChangeRequest) {
        require(request.proposer_id == account.uid && request.status == "pending" && request.payload.isNotEmpty())
        FirebaseTodoChangeRepository(functions).propose(ChangeSubmission(groupId, request.id, request.todo_id,
            request.base, request.payload, request.reason))
    }
    override suspend fun sendRequest(request: CareRequest) {
        require(request.from_user_id == account.uid && request.status == "pending" && request.content.isNotBlank())
        groupRef(request.group_id).collection("requests").document(request.id).set(request).awaitGroup()
    }
    override suspend fun respondRequest(groupId: String, requestId: String, accepted: Boolean) {
        val ref = groupRef(groupId).collection("requests").document(requestId)
        val status = if (accepted) "accepted" else "rejected"
        db.runTransaction { tx ->
            val current = tx.get(ref)
            check(current.getString("to_user_id") == account.uid)
            if (current.getString("status") != status) {
                check(current.getString("status") == "pending")
                tx.update(ref, "status", status)
            }
        }.awaitGroup()
    }
    override suspend fun notifications(): List<Notification> = userRef.collection("notifications")
        .get(Source.SERVER).awaitGroup().toObjects(Notification::class.java)
    override suspend fun markNotificationRead(id: String) {
        userRef.collection("notifications").document(id).update("is_read", true).awaitGroup()
    }

    override suspend fun saveDog(dog: Dog) {
        require(dog.name.isNotBlank() && dog.name.length <= 20)
        require(dog.weight == null || (dog.weight > 0 && dog.weight <= 200))
        dog.birth?.let { java.time.LocalDate.parse(it) }
        groupRef(dog.group_id).collection("dogs").document(dog.id).set(dog).awaitGroup()
    }

    override suspend fun saveTodo(todo: Todo) {
        require(validTodoInput(todo))
        groupRef(todo.group_id).collection("todos").document(todo.id).set(todo).awaitGroup()
    }

    override suspend fun updateTodo(todo: Todo) {
        require(validTodoInput(todo))
        // Update cannot recreate an already-deleted schedule or overwrite its original creator.
        groupRef(todo.group_id).collection("todos").document(todo.id).update(mapOf(
            "title" to todo.title, "due_at" to todo.due_at, "dog_id" to todo.dog_id,
            "repeat_rule" to mapOf("frequency" to todo.repeat_rule.frequency, "weekdays" to todo.repeat_rule.weekdays),
            "note" to todo.note)).awaitGroup()
    }

    override suspend fun deleteTodo(groupId: String, todoId: String) {
        groupRef(groupId).collection("todos").document(todoId).delete().awaitGroup()
    }

    override suspend fun careHistory(groupId: String, day: String, timezone: String): List<CareHistoryItem> {
        val date = java.time.LocalDate.parse(day)
        val zone = java.time.ZoneId.of(timezone)
        val start = com.google.firebase.Timestamp(java.util.Date.from(date.atStartOfDay(zone).toInstant()))
        val end = com.google.firebase.Timestamp(java.util.Date.from(date.plusDays(1).atStartOfDay(zone).toInstant()))
        val ref = groupRef(groupId)
        val logs = ref.collection("todoLogs").whereGreaterThanOrEqualTo("done_at", start)
            .whereLessThan("done_at", end).get(Source.SERVER).awaitGroup().toObjects(TodoLog::class.java)
        val manual = ref.collection("careRecords").whereGreaterThanOrEqualTo("done_at", start)
            .whereLessThan("done_at", end).get(Source.SERVER).awaitGroup().toObjects(CareRecord::class.java)
        val oldTitles = if (logs.any { it.title.isBlank() }) ref.collection("todos").get(Source.SERVER).awaitGroup()
            .toObjects(Todo::class.java).associateBy { it.id } else emptyMap()
        return mergeCareHistory(logs, manual, oldTitles, day)
    }
    override suspend fun saveCareRecord(record: CareRecord) {
        require(record.done_by == account.uid && record.title.isNotBlank() && record.title.length <= 100)
        require(record.done_at != null && record.done_at.toDate().time <= System.currentTimeMillis())
        val ref = groupRef(record.group_id).collection("careRecords").document(record.id)
        db.runTransaction { tx ->
            val old = tx.get(ref)
            if (old.exists()) {
                val existing = old.toObject(CareRecord::class.java)!!
                check(existing.copy(created_at = null) == record.copy(created_at = null)) { "다른 기록 ID예요." }
            } else tx.set(ref, mapOf("id" to record.id, "group_id" to record.group_id, "title" to record.title,
                "dog_id" to record.dog_id, "done_by" to account.uid, "done_at" to record.done_at,
                "created_at" to FieldValue.serverTimestamp()))
        }.awaitGroup()
    }
    override suspend fun deleteCareRecord(groupId: String, id: String) {
        groupRef(groupId).collection("careRecords").document(id).delete().awaitGroup()
    }

    override suspend fun setCompleted(groupId: String, todoId: String, day: String, completed: Boolean) {
        java.time.LocalDate.parse(day)
        val ref = groupRef(groupId).collection("todoLogs").document(logId(todoId, day))
        try { db.runTransaction { tx ->
            val current = tx.get(ref)
            if (completed && !current.exists()) {
                val todo = tx.get(groupRef(groupId).collection("todos").document(todoId))
                check(todo.exists())
                tx.set(ref, mapOf("id" to ref.id, "todo_id" to todoId,
                    "done_by" to account.uid, "done_at" to FieldValue.serverTimestamp(), "occurrence_day" to day,
                    "title" to todo.getString("title"), "dog_id" to todo.getString("dog_id")))
            }
            else if (!completed && current.exists()) tx.delete(ref)
        }.awaitGroup() } catch (error: FirebaseFirestoreException) {
            if (error.code != FirebaseFirestoreException.Code.PERMISSION_DENIED) throw error
            // Recheck under ordinary read rules: same occurrence already completed/undone is success.
            val exists = ref.get(Source.SERVER).awaitGroup().exists()
            if (exists != completed) throw error
        }
    }
}

internal suspend fun <T> Task<T>.awaitGroup(): T = suspendCancellableCoroutine { continuation ->
    addOnCompleteListener { if (continuation.isActive) {
        if (it.isSuccessful) continuation.resume(it.result)
        else continuation.resumeWithException(it.exception ?: IllegalStateException("요청이 취소됐어요."))
    } }
}
