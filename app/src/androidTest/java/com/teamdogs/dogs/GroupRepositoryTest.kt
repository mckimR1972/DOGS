package com.teamdogs.dogs

import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.gms.tasks.Tasks
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.*
import com.teamdogs.dogs.auth.SignedInUser
import com.teamdogs.dogs.group.*
import com.teamdogs.dogs.prototype.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.util.UUID
import java.util.concurrent.TimeUnit

class GroupRepositoryTest {
    private val apps = mutableListOf<FirebaseApp>()
    private val databases = mutableListOf<FirebaseFirestore>()
    @Before fun emulatorOnly() { assumeTrue(InstrumentationRegistry.getArguments().getString("firestoreEmulator") == "true") }
    private fun client(): Triple<SignedInUser, FirebaseFirestore, FirestoreGroupRepository> {
        val app = FirebaseApp.initializeApp(InstrumentationRegistry.getInstrumentation().targetContext,
            FirebaseOptions.Builder().setProjectId("demo-dogs-onboarding").setApplicationId("1:1234567890:android:dogs")
                .setApiKey("fake-api-key").build(), "group-test-${UUID.randomUUID()}")
        apps += app
        val host = if (InstrumentationRegistry.getArguments().getString("loopbackEmulator") == "true") "127.0.0.1" else "10.0.2.2"
        val auth = FirebaseAuth.getInstance(app); auth.useEmulator(host,9099)
        val db = FirebaseFirestore.getInstance(app)
        db.firestoreSettings = FirebaseFirestoreSettings.Builder().setLocalCacheSettings(MemoryCacheSettings.newBuilder().build()).build()
        db.useEmulator(host,8080); databases += db
        Tasks.await(auth.signInAnonymously(),20,TimeUnit.SECONDS)
        val user=SignedInUser("테스트 보호자","",auth.currentUser!!.uid)
        return Triple(user,db,FirestoreGroupRepository(user,db))
    }
    private fun seed() = CareState(ready=true,nickname="테스트 보호자",groupName="함께 돌봐요",
        pets=listOf(Pet("pet-1","초코","/local/profile.jpg")),
        tasks=listOf(CareTask("task-1","산책","19:30","pet-1",done=true)))
    @After fun cleanup() {
        databases.forEach { Tasks.await(it.terminate(),60,TimeUnit.SECONDS) }; apps.forEach { it.delete() }
    }
    @Test fun firstSetupUsesSeparateDocumentsAndRoundTripsNullableFields() = runBlocking {
        val (user,db,repo)=client(); assertNull(repo.load())
        val result=repo.saveSetup(seed())
        assertEquals(user.uid,result.group.leader_id)
        assertEquals("leader",result.members.single().role)
        assertEquals("",result.dogs.single().photo)
        assertNull(result.dogs.single().birth); assertNull(result.dogs.single().weight)
        assertEquals(result.group.id,result.dogs.single().group_id)
        assertEquals(result.dogs.single().id,result.todos.single().dog_id)
        assertTrue(result.logs.isEmpty()) // Initial input does not create completion records.
        assertEquals(result,repo.load())
    }
    @Test fun setupRetryPreservesEditedGroupDocuments() = runBlocking {
        val (_,_,repo)=client()
        val created=repo.saveSetup(seed())
        repo.saveDog(created.dogs.single().copy(name="변경한 이름",breed="푸들",birth="2020-03-01",weight=4.2))
        val retried=repo.saveSetup(seed())
        assertEquals(created.group.id,retried.group.id)
        assertEquals("변경한 이름",retried.dogs.single().name)
        assertEquals(1,retried.todos.size)
        assertEquals(4.2,retried.dogs.single().weight!!,0.0)
    }
    @Test fun concurrentBootstrapAndCompletionAreIdempotent() = runBlocking {
        val (user,db,repo)=client()
        val second=FirestoreGroupRepository(user,db)
        val results=coroutineScope { listOf(async { repo.saveSetup(seed()) },async { second.saveSetup(seed()) }).awaitAll() }
        assertEquals(results[0].group.id,results[1].group.id)
        val group=results[0]; val todo=group.todos.single()
        coroutineScope { listOf(async { repo.setCompleted(group.group.id,todo.id,group.day,true) },async { second.setCompleted(group.group.id,todo.id,group.day,true) }).awaitAll() }
        val log=repo.load()!!.logs.single()
        assertEquals(user.uid,log.done_by); assertNotNull(log.done_at)
        repo.setCompleted(group.group.id,todo.id,group.day,false)
        assertTrue(repo.load()!!.logs.isEmpty())
    }
    @Test fun commonTodoAndOfflineServerRead() = runBlocking {
        val (user,db,repo)=client(); val group=repo.saveSetup(seed())
        repo.saveTodo(Todo("common",group.group.id,null,"공통 돌봄",RepeatRule("weekly",listOf(1,3,5)),"12:00",user.uid))
        val common=repo.load()!!.todos.first { it.id=="common" }
        assertNull(common.dog_id); assertEquals(listOf(1,3,5),common.repeat_rule.weekdays)
        Tasks.await(db.disableNetwork(),10,TimeUnit.SECONDS)
        assertTrue(runCatching { repo.load() }.isFailure)
        Tasks.await(db.enableNetwork(),10,TimeUnit.SECONDS)
        repo.deleteTodo(group.group.id,"common")
        assertEquals(1,repo.load()!!.todos.size)
    }

    @Test fun leaderEditsExistingTodoWithoutChangingHistory() = runBlocking {
        val (_, _, repo) = client()
        val created = repo.saveSetup(seed())
        val group = created.group.id
        val todo = created.todos.single()
        val original = CareTask(todo.id, todo.title, todo.due_at, todo.dog_id.orEmpty())
        repo.setCompleted(group, todo.id, created.day, true)
        val logs = repo.load()!!.logs
        assertEquals(original.title, logs.single().title)
        val latest = todo.copy(note = "줄 챙기기", repeat_rule = RepeatRule("weekly", listOf(1, 4)))
        repo.saveTodo(latest)

        val newTitle = "긴 산책".repeat(15)
        val expected = latest.copy(title = newTitle, due_at = "", dog_id = null)
        assertEquals(expected, repo.editTodo(group, original, newTitle, "", ""))
        assertEquals(expected, repo.editTodo(group, original, newTitle, "", ""))
        val reloaded = repo.load()!!
        assertEquals(expected, reloaded.todos.single())
        assertEquals(logs, reloaded.logs)
        assertEquals(todo.dog_id, logs.single().dog_id)
    }

    @Test fun staleEditCannotOverwriteOrRecreateTodo() = runBlocking {
        val (_, _, repo) = client()
        val created = repo.saveSetup(seed())
        val group = created.group.id
        val todo = created.todos.single()
        val original = CareTask(todo.id, todo.title, todo.due_at, todo.dog_id.orEmpty())
        repo.editTodo(group, original, "변경된 이름", original.time, original.petId)
        val updated = repo.editTodo(group, original, original.title, "15:10", original.petId)
        assertEquals(todo.copy(title = "변경된 이름", due_at = "15:10"), updated)
        val conflict = runCatching { repo.editTodo(group, original, "서로 다른 이름", "", "") }.exceptionOrNull()
        assertTrue("conflict: $conflict", conflict is TodoEditException)
        assertEquals(updated, repo.load()!!.todos.single())

        repo.deleteTodo(group, original.id)
        val deleted = runCatching { repo.editTodo(group, original, "다시 수정", "", "") }.exceptionOrNull()
        assertTrue("deleted: $deleted", deleted is TodoEditException)
        assertTrue(repo.load()!!.todos.isEmpty())
    }

    @Test fun commonCompletionKeepsItsTargetAlongsideLegacyLogs() = runBlocking {
        val (user, db, repo) = client()
        val created = repo.saveSetup(seed())
        val group = created.group.id
        val legacy = created.todos.single()
        val legacyId = logId(legacy.id, created.day)
        Tasks.await(db.document("groups/$group/todoLogs/$legacyId").set(mapOf("id" to legacyId,
            "todo_id" to legacy.id, "done_by" to user.uid, "done_at" to FieldValue.serverTimestamp(),
            "occurrence_day" to created.day)), 15, TimeUnit.SECONDS)
        val common = legacy.copy(id = "common", title = "함께 산책", dog_id = null)
        repo.saveTodo(common)
        repo.setCompleted(group, common.id, created.day, true)
        repo.editTodo(group, CareTask(common.id, common.title, common.due_at, ""), "개별 산책",
            common.due_at, created.dogs.single().id)

        val history = repo.careHistory(group, created.day, created.group.timezone).associateBy { it.todoId }
        assertEquals(legacy.dog_id, history.getValue(legacy.id).dogId)
        assertEquals(common.title, history.getValue(common.id).title)
        assertNull(history.getValue(common.id).dogId)
    }

    @Test fun groupViewModelPublishesOnlySuccessfulEdits() = runBlocking {
        val (_, _, repo) = client()
        val created = repo.saveSetup(seed())
        val group = created.group.id
        val model = GroupViewModel(repo)
        val loaded = withTimeout(25_000) { model.state.first { it.initialized } }
        val todo = loaded.snapshot!!.todos.single()
        val original = CareTask(todo.id, todo.title, todo.due_at, todo.dog_id.orEmpty())
        model.edit(group, original, "오후 산책", "15:00", "")
        val confirmed = model.state.value
        val confirmedTodos = requireNotNull(confirmed.snapshot).todos
        assertFalse(confirmed.busy)
        assertEquals(todo.copy(title = "오후 산책", due_at = "15:00", dog_id = null), confirmedTodos.single())
        assertEquals(confirmedTodos, repo.load()!!.todos)
        val conflict = runCatching { model.edit(group, original, "오전 산책", "09:00", original.petId) }.exceptionOrNull()
        assertTrue("conflict: $conflict", conflict is TodoEditException)
        assertEquals(confirmed, model.state.value)
    }

    @Test fun optionalTimeAndCareHistoryRoundTrip() = runBlocking {
        val (user,_,repo)=client();val g=repo.saveSetup(seed())
        repo.saveTodo(Todo("untimed",g.group.id,null,"빗질",RepeatRule(),"",user.uid))
        assertEquals("",repo.load()!!.todos.first {it.id=="untimed"}.due_at)
        repo.setCompleted(g.group.id,"untimed",g.day,true)
        repo.saveTodo(Todo("untimed",g.group.id,null,"바뀐 제목",RepeatRule(),"",user.uid))
        assertEquals("빗질",repo.careHistory(g.group.id,g.day,g.group.timezone).single().title)
        repo.deleteTodo(g.group.id,"untimed")
        assertEquals("빗질",repo.careHistory(g.group.id,g.day,g.group.timezone).single().title)
        val yesterday=java.time.LocalDate.parse(g.day).minusDays(1)
        val instant=yesterday.atTime(12,30).atZone(java.time.ZoneId.of(g.group.timezone)).toInstant()
        val record=CareRecord("manual",g.group.id,"간식 줬어요",g.dogs.first().id,user.uid,com.google.firebase.Timestamp(java.util.Date.from(instant)))
        repo.saveCareRecord(record);repo.saveCareRecord(record)
        val history=repo.careHistory(g.group.id,yesterday.toString(),g.group.timezone)
        assertEquals(1,history.size);assertNull(history.single().todoId)
        assertEquals(record.done_at,history.single().performedAt)
        assertEquals(1,repo.careHistory(g.group.id,g.day,g.group.timezone).size)
        repo.deleteCareRecord(g.group.id,record.id)
        assertTrue(repo.careHistory(g.group.id,yesterday.toString(),g.group.timezone).isEmpty())
    }
    @Test fun outsiderCannotReadOrReplaceMembership() = runBlocking {
        val (_,_,repo)=client(); val g=repo.saveSetup(seed()); val (other,db,_)=client()
        assertTrue(runCatching { Tasks.await(db.document("groups/${g.group.id}").get(Source.SERVER),10,TimeUnit.SECONDS) }.isFailure)
        assertTrue(runCatching { Tasks.await(db.document("groups/${g.group.id}/members/${other.uid}").set(
            mapOf("group_id" to g.group.id,"user_id" to other.uid,"role" to "leader","joined_at" to FieldValue.serverTimestamp())),10,TimeUnit.SECONDS) }.isFailure)
    }
}
