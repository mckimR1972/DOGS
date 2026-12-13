package com.teamdogs.dogs.group

import com.teamdogs.dogs.localized
import com.google.firebase.Timestamp
import com.google.firebase.firestore.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.*
import java.time.*
import java.util.Date

// Include metadata so an offline cache is never presented as confirmed shared state.
internal fun DocumentReference.watch(): Flow<LiveValue<DocumentSnapshot>> = callbackFlow {
    val registration = addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
        if (error != null) close(error)
        else if (snapshot != null) trySend(LiveValue(snapshot, snapshot.metadata.isFromCache || snapshot.metadata.hasPendingWrites()))
    }
    awaitClose { registration.remove() }
}.conflate()
internal fun Query.watch(): Flow<LiveValue<QuerySnapshot>> = callbackFlow {
    val registration = addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
        if (error != null) close(error)
        else if (snapshot != null) trySend(LiveValue(snapshot, snapshot.metadata.isFromCache || snapshot.metadata.hasPendingWrites()))
    }
    awaitClose { registration.remove() }
}.conflate()

// Only the clock is checked periodically; no Firestore polling. Rebind today's log query at midnight.
internal fun groupDays(timezone: String, now: () -> Instant = { Instant.now() }): Flow<String> = flow {
    val zone = ZoneId.of(timezone)
    while (currentCoroutineContext().isActive) {
        emit(now().atZone(zone).toLocalDate().toString())
        delay(1_000)
    }
}.distinctUntilChanged()

@OptIn(ExperimentalCoroutinesApi::class)
internal fun observeGroup(db: FirebaseFirestore, uid: String): Flow<GroupUpdate> =
    db.document("users/$uid").watch().flatMapLatest { userValue ->
        val user = userValue.value.toObject(User::class.java)
        check(user == null || user.schema_version == 2L) { localized("지원하지 않는 사용자 데이터 버전이에요.", "Unsupported user data version.") }
        val gid = user?.active_group_id
        if (gid == null) flowOf(GroupUpdate(null, userValue.fromCache, loading = userValue.fromCache))
        else flow {
            emit(GroupUpdate(null, loading = true, groupId = gid))
            val ref = db.document("groups/$gid")
            emitAll(ref.watch().flatMapLatest { groupValue ->
                val group = groupValue.value.toObject(Group::class.java)
                if (group == null) {
                    if (groupValue.fromCache) flowOf(GroupUpdate(null, fromCache = true, loading = true, groupId = gid))
                    else throw IllegalStateException(localized("그룹을 찾을 수 없어요.", "Group not found."))
                } else groupDays(group.timezone).flatMapLatest { day ->
                    combine(ref.collection("members").watch(), ref.collection("dogs").watch(),
                        ref.collection("todos").watch(), ref.collection("todoLogs").whereEqualTo("occurrence_day", day).watch(),
                        ref.collection("formerMembers").watch(), ref.collection("changeRequests").watch()) { values ->
                        val members=values[0];val dogs=values[1];val todos=values[2];val logs=values[3];val former=values[4];val changes=values[5]
                        val cached = userValue.fromCache || groupValue.fromCache ||
                            values.any { it.fromCache }
                        val people = members.value.toObjects(GroupMember::class.java)
                        if (people.none { it.user_id == uid }) {
                            if (!cached) throw FirebaseFirestoreException(localized("그룹 소속이 변경됐어요.", "Group membership changed."), FirebaseFirestoreException.Code.PERMISSION_DENIED)
                            GroupUpdate(null, fromCache = true, loading = true, groupId = gid)
                        } else GroupUpdate(GroupSnapshot(user, group, people,
                            dogs.value.toObjects(Dog::class.java).sortedBy { it.id }, todos.value.toObjects(Todo::class.java),
                            logs.value.toObjects(TodoLog::class.java), day, former.value.toObjects(FormerGroupMember::class.java), changes.value.toObjects(ChangeRequest::class.java)), cached)
                    }
                }
            })
        }
    }.distinctUntilChanged()

internal fun observeHistory(db: FirebaseFirestore, groupId: String, day: String, timezone: String): Flow<LiveValue<List<CareHistoryItem>>> {
    val date = LocalDate.parse(day)
    val zone = ZoneId.of(timezone)
    val start = Timestamp(Date.from(date.atStartOfDay(zone).toInstant()))
    val end = Timestamp(Date.from(date.plusDays(1).atStartOfDay(zone).toInstant()))
    val ref = db.document("groups/$groupId")
    return combine(ref.collection("todoLogs").whereGreaterThanOrEqualTo("done_at", start).whereLessThan("done_at", end).watch(),
        ref.collection("careRecords").whereGreaterThanOrEqualTo("done_at", start).whereLessThan("done_at", end).watch(),
        ref.collection("todos").watch()) { logs, manual, todos ->
        val titles = todos.value.toObjects(Todo::class.java).associateBy { it.id }
        LiveValue(mergeCareHistory(logs.value.toObjects(TodoLog::class.java),
            manual.value.toObjects(CareRecord::class.java), titles, day),
            logs.fromCache || manual.fromCache || todos.fromCache)

    }.distinctUntilChanged()
}

// A null dog_id in a snapshotted log means common care, not a missing historical tag.
internal fun mergeCareHistory(logs: List<TodoLog>, manual: List<CareRecord>, titles: Map<String, Todo>, day: String): List<CareHistoryItem> =
    (logs.mapNotNull { log -> log.done_at?.let {
        CareHistoryItem(log.id, log.title.ifBlank { titles[log.todo_id]?.title ?: localized("완료한 돌봄", "Completed care") },
            if (log.title.isBlank()) log.dog_id ?: titles[log.todo_id]?.dog_id else log.dog_id,
            log.done_by, it, log.occurrence_day, log.todo_id)
    } } + manual.mapNotNull { record -> record.done_at?.let {
        CareHistoryItem(record.id, record.title, record.dog_id, record.done_by, it, day)
    } }).sortedByDescending { it.performedAt }
