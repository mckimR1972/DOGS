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
import kotlinx.coroutines.flow.*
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
                .setApiKey("A".repeat(39)).build(), "group-test-${UUID.randomUUID()}")
        apps += app
        val auth = FirebaseAuth.getInstance(app); auth.useEmulator("10.0.2.2",9099)
        val db = FirebaseFirestore.getInstance(app)
        db.firestoreSettings = FirebaseFirestoreSettings.Builder().setLocalCacheSettings(MemoryCacheSettings.newBuilder().build()).build()
        db.useEmulator("10.0.2.2",8080); databases += db
        com.google.firebase.functions.FirebaseFunctions.getInstance(app,"asia-northeast3").useEmulator("10.0.2.2",5001)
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
    @Test fun familyInviteJoinAndSharedCompletionRoundTrip() = runBlocking {
        val (owner, ownerDb, ownerRepo) = client()
        val group = ownerRepo.saveSetup(seed())
        val ownerInvites = com.teamdogs.dogs.group.FirebaseGroupInviteRepository(
            com.google.firebase.functions.FirebaseFunctions.getInstance(ownerDb.app,"asia-northeast3"))
        val invite = ownerInvites.manage(group.group.id,"issue",UUID.randomUUID().toString())!!
        val (member, memberDb, memberRepo) = client()
        val memberInvites = com.teamdogs.dogs.group.FirebaseGroupInviteRepository(
            com.google.firebase.functions.FirebaseFunctions.getInstance(memberDb.app,"asia-northeast3"))
        val preview = memberInvites.preview(invite.code.lowercase())
        memberInvites.join(invite.code,preview,"새 가족",UUID.randomUUID().toString())
        val joined = memberRepo.load()!!
        assertEquals(group.group.id,joined.group.id)
        assertEquals("member",joined.members.first { it.user_id==member.uid }.role)
        assertEquals(group.dogs,joined.dogs)
        assertEquals("테스트 보호자",joined.members.first { it.user_id==owner.uid }.display_name)
        assertTrue(runCatching { memberInvites.manage(group.group.id,"get",UUID.randomUUID().toString()) }.isFailure)
        memberRepo.setCompleted(group.group.id,group.todos.single().id,group.day,true)
        val refreshed = ownerRepo.load()!!
        assertEquals(member.uid,refreshed.logs.single().done_by)
        assertEquals("새 가족",refreshed.members.first { it.user_id==member.uid }.display_name)
        ownerInvites.manage(group.group.id,"revoke",UUID.randomUUID().toString())
        assertNotNull(memberRepo.load())
    }
    @Test fun transferThenLeavePreservesSharedHistoryAndAllowsRejoin() = runBlocking {
        val (owner, ownerDb, ownerRepo)=client();val group=ownerRepo.saveSetup(seed())
        val ownerFunctions=com.google.firebase.functions.FirebaseFunctions.getInstance(ownerDb.app,"asia-northeast3")
        val ownerMembership=FirebaseGroupMembershipRepository(ownerFunctions)
        val invite=FirebaseGroupInviteRepository(ownerFunctions).manage(group.group.id,"issue",UUID.randomUUID().toString())!!
        val (member,memberDb,memberRepo)=client()
        val memberFunctions=com.google.firebase.functions.FirebaseFunctions.getInstance(memberDb.app,"asia-northeast3")
        val memberInvites=FirebaseGroupInviteRepository(memberFunctions)
        memberInvites.join(invite.code,memberInvites.preview(invite.code),"가족",UUID.randomUUID().toString())
        ownerRepo.setCompleted(group.group.id,group.todos.single().id,group.day,true)
        ownerMembership.change(group.group.id,"transfer",member.uid,false,UUID.randomUUID().toString())
        assertEquals(member.uid,ownerRepo.load()!!.group.leader_id)
        val leaveId=UUID.randomUUID().toString()
        ownerMembership.change(group.group.id,"leave",null,false,leaveId);assertNull(ownerRepo.load())
        val remaining=memberRepo.load()!!;assertEquals(owner.uid,remaining.logs.single().done_by)
        assertEquals("테스트 보호자",remaining.memberName(owner.uid))
        val next=memberInvites.manage(group.group.id,"issue",UUID.randomUUID().toString())!!
        FirebaseGroupInviteRepository(ownerFunctions).join(next.code,InvitePreview(group.group.id,group.group.name),"재가입 가족",UUID.randomUUID().toString())
        ownerMembership.change(group.group.id,"leave",null,false,leaveId)
        assertNotNull(ownerRepo.load())
    }
    @Test fun soloCloseAllowsNewGroupWithoutDestroyingPreviousData() = runBlocking {
        val (_,db,repo)=client();val first=repo.saveSetup(seed())
        val membership=FirebaseGroupMembershipRepository(com.google.firebase.functions.FirebaseFunctions.getInstance(db.app,"asia-northeast3"))
        assertTrue(runCatching { membership.change(first.group.id,"leave",null,false,UUID.randomUUID().toString()) }.isFailure)
        membership.change(first.group.id,"leave",null,true,UUID.randomUUID().toString());assertNull(repo.load())
        assertTrue(runCatching { db.document("groups/${first.group.id}").get(Source.SERVER).awaitGroup() }.isFailure)
        val second=repo.saveSetup(seed());assertNotEquals(first.group.id,second.group.id)
        assertEquals(1,second.dogs.size)
    }
    @Test fun editRepeatThenDeletePreservesCompletedHistoryAndCannotResurrect() = runBlocking {
        val (_,_,repo)=client();val group=repo.saveSetup(seed());val old=group.todos.single()
        repo.setCompleted(group.group.id,old.id,group.day,true)
        val changed=old.copy(title="수정된 산책",dog_id=null,due_at="",repeat_rule=RepeatRule("weekly",listOf(1,3,7)))
        repo.updateTodo(changed)
        assertEquals(changed,repo.load()!!.todos.single())
        assertEquals(old.title,repo.careHistory(group.group.id,group.day,group.group.timezone).single().title)
        repo.deleteTodo(group.group.id,old.id)
        assertTrue(repo.load()!!.todos.isEmpty())
        val history=repo.careHistory(group.group.id,group.day,group.group.timezone).single()
        assertEquals(old.title,history.title);assertEquals(old.dog_id,history.dogId)
        assertTrue(runCatching { repo.updateTodo(changed) }.isFailure)
        assertTrue(repo.load()!!.todos.isEmpty())
        repo.setCompleted(group.group.id,old.id,group.day,false)
        assertTrue(repo.careHistory(group.group.id,group.day,group.group.timezone).isEmpty())
    }
    @Test fun onlyCurrentLeaderCanEditAndDeleteAfterTransfer() = runBlocking {
        val (owner,db,repo)=client();val group=repo.saveSetup(seed());val old=group.todos.single()
        val functions=com.google.firebase.functions.FirebaseFunctions.getInstance(db.app,"asia-northeast3")
        val invite=FirebaseGroupInviteRepository(functions).manage(group.group.id,"issue",UUID.randomUUID().toString())!!
        val (member,memberDb,memberRepo)=client()
        val memberInvites=FirebaseGroupInviteRepository(com.google.firebase.functions.FirebaseFunctions.getInstance(memberDb.app,"asia-northeast3"))
        memberInvites.join(invite.code,memberInvites.preview(invite.code),"가족",UUID.randomUUID().toString())
        val changed=old.copy(title="요일별 산책",repeat_rule=RepeatRule("weekly",listOf(2,4)))
        assertTrue(runCatching { memberRepo.updateTodo(changed) }.isFailure)
        assertTrue(runCatching { memberRepo.deleteTodo(group.group.id,old.id) }.isFailure)
        FirebaseGroupMembershipRepository(functions).change(group.group.id,"transfer",member.uid,false,UUID.randomUUID().toString())
        memberRepo.updateTodo(changed)
        assertEquals(owner.uid,memberRepo.load()!!.todos.single().created_by)
        assertTrue(runCatching { repo.updateTodo(old) }.isFailure)
        assertTrue(runCatching { repo.deleteTodo(group.group.id,old.id) }.isFailure)
        memberRepo.deleteTodo(group.group.id,old.id);assertTrue(memberRepo.load()!!.todos.isEmpty())
    }
    private suspend fun family(): Pair<Triple<SignedInUser,FirebaseFirestore,FirestoreGroupRepository>,Triple<SignedInUser,FirebaseFirestore,FirestoreGroupRepository>> {
        val owner=client();val group=owner.third.saveSetup(seed())
        val invites=FirebaseGroupInviteRepository(com.google.firebase.functions.FirebaseFunctions.getInstance(owner.second.app,"asia-northeast3"))
        val code=invites.manage(group.group.id,"issue",UUID.randomUUID().toString())!!
        val member=client();val join=FirebaseGroupInviteRepository(com.google.firebase.functions.FirebaseFunctions.getInstance(member.second.app,"asia-northeast3"))
        join.join(code.code,join.preview(code.code),"실시간 가족",UUID.randomUUID().toString())
        return owner to member
    }
    private suspend fun StateFlow<GroupUpdate>.awaitSnapshot(predicate:(GroupSnapshot)->Boolean):GroupSnapshot =
        withTimeout(25_000){first{!it.fromCache && it.snapshot?.let(predicate)==true}.snapshot!!}

    @Test fun twoDifferentAccountsCompleteConcurrentlyProduceOneImmutableLogAndLiveHistory()=runBlocking<Unit> {
        val (a,b)=family();val group=a.third.load()!!;val todo=group.todos.single()
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Default)
        try {
            val left=a.third.observe().stateIn(scope,SharingStarted.Eagerly,GroupUpdate(null,loading=true))
            val right=b.third.observe().stateIn(scope,SharingStarted.Eagerly,GroupUpdate(null,loading=true))
            val history=a.third.observeCareHistory(group.group.id,group.day,group.group.timezone)
                .stateIn(scope,SharingStarted.Eagerly,LiveValue(emptyList(),true))
            left.awaitSnapshot{it.logs.isEmpty()};right.awaitSnapshot{it.logs.isEmpty()}
            repeat(5) {
                val gate=CompletableDeferred<Unit>()
                val calls=listOf(async(Dispatchers.Default){gate.await();a.third.setCompleted(group.group.id,todo.id,group.day,true)},
                    async(Dispatchers.Default){gate.await();b.third.setCompleted(group.group.id,todo.id,group.day,true)})
                gate.complete(Unit);calls.awaitAll()
                val log=left.awaitSnapshot{it.logs.size==1 && it.logs.single().done_at!=null}.logs.single()
                assertTrue(log.done_by in listOf(a.first.uid,b.first.uid))
                assertEquals(log,right.awaitSnapshot{it.logs.singleOrNull()==log}.logs.single())
                withTimeout(25_000){history.first{!it.fromCache && it.value.size==1 && it.value.single().actor==log.done_by}}
                // Both retries remain completion requests, never an implicit undo or author/time replacement.
                a.third.setCompleted(group.group.id,todo.id,group.day,true);b.third.setCompleted(group.group.id,todo.id,group.day,true)
                assertEquals(log,a.third.load()!!.logs.single())
                a.third.setCompleted(group.group.id,todo.id,group.day,false)
                left.awaitSnapshot{it.logs.isEmpty()};right.awaitSnapshot{it.logs.isEmpty()}
                withTimeout(25_000){history.first{!it.fromCache && it.value.isEmpty()}}
            }
        } finally {scope.coroutineContext.job.cancelAndJoin()}
    }
    @Test fun remoteScheduleAndManualHistoryChangesRecoverAfterOfflineWithoutRefresh()=runBlocking<Unit> {
        val (a,b)=family();val group=a.third.load()!!;val old=group.todos.single()
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Default)
        try {
            val updates=b.third.observe().stateIn(scope,SharingStarted.Eagerly,GroupUpdate(null,loading=true))
            val history=b.third.observeCareHistory(group.group.id,group.day,group.group.timezone)
                .stateIn(scope,SharingStarted.Eagerly,LiveValue(emptyList(),true))
            updates.awaitSnapshot{it.todos.singleOrNull()==old}
            a.third.updateTodo(old.copy(title="수정된 급여",repeat_rule=RepeatRule("weekly",listOf(1,4))))
            updates.awaitSnapshot{it.todos.singleOrNull()?.title=="수정된 급여" && it.todos.single().repeat_rule.weekdays==listOf(1,4)}
            b.second.disableNetwork().awaitGroup()
            withTimeout(25_000){updates.first{it.fromCache}}
            a.third.saveTodo(old.copy(id="new-live",title="새 일정"))
            b.second.enableNetwork().awaitGroup()
            updates.awaitSnapshot{it.todos.size==2 && it.todos.any{t->t.id=="new-live"}}
            // Use an unambiguously performed time, not the device/server clock boundary.
            val performed=com.google.firebase.Timestamp(java.util.Date.from(java.time.LocalDate.parse(group.day)
                .atStartOfDay(java.time.ZoneId.of(group.group.timezone)).toInstant()))
            val record=CareRecord("live-manual",group.group.id,"함께 간식",null,a.first.uid,performed)
            a.third.saveCareRecord(record)
            withTimeout(25_000){history.first{!it.fromCache && it.value.any{r->r.id==record.id}}}
            a.third.deleteCareRecord(group.group.id,record.id)
            withTimeout(25_000){history.first{!it.fromCache && it.value.isEmpty()}}
            a.third.deleteTodo(group.group.id,old.id)
            updates.awaitSnapshot{it.todos.size==1 && it.todos.single().id=="new-live"}
        } finally {b.second.enableNetwork().awaitGroup();scope.coroutineContext.job.cancelAndJoin()}
    }
    @Test fun liveViewModelDropsDepartedGroupAndReceivesNewMembershipWithoutRefresh()=runBlocking<Unit> {
        val (_,db,repo)=client();val first=repo.saveSetup(seed())
        val model=withContext(Dispatchers.Main){GroupViewModel(repo).also{it.start()}}
        try {
            withTimeout(25_000){model.state.first{!it.syncing && it.snapshot?.group?.id==first.group.id}}
            FirebaseGroupMembershipRepository(com.google.firebase.functions.FirebaseFunctions.getInstance(db.app,"asia-northeast3"))
                .change(first.group.id,"leave",null,true,UUID.randomUUID().toString())
            withTimeout(25_000){model.state.first{it.initialized && !it.syncing && it.snapshot==null}}
            val second=repo.saveSetup(seed())
            withTimeout(25_000){model.state.first{!it.syncing && it.snapshot?.group?.id==second.group.id}}
            assertNotEquals(first.group.id,model.state.value.snapshot!!.group.id)
        } finally {withContext(Dispatchers.Main){model.stop()}}
    }
    @Test fun proposalApprovalAndRejectionReachBothAccountsWithoutRefresh()=runBlocking<Unit> {
        val (a,b)=family();val group=a.third.load()!!;val original=group.todos.single()
        val owner=FirebaseTodoChangeRepository(com.google.firebase.functions.FirebaseFunctions.getInstance(a.second.app,"asia-northeast3"))
        val member=FirebaseTodoChangeRepository(com.google.firebase.functions.FirebaseFunctions.getInstance(b.second.app,"asia-northeast3"))
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Default)
        try {
            val left=a.third.observe().stateIn(scope,SharingStarted.Eagerly,GroupUpdate(null,loading=true))
            val right=b.third.observe().stateIn(scope,SharingStarted.Eagerly,GroupUpdate(null,loading=true))
            left.awaitSnapshot{it.changes.isEmpty()};right.awaitSnapshot{it.changes.isEmpty()}
            val changed=original.copy(title="제안으로 바뀐 산책",due_at="",repeat_rule=RepeatRule("weekly",listOf(2,4)),dog_id=null)
            val id=UUID.randomUUID().toString()
            member.propose(ChangeSubmission(group.group.id,id,original.id,original.changeFields(),changed.changeFields(),"가족 일정"))
            val pending=left.awaitSnapshot{it.changes.any{r->r.id==id && r.status=="pending"}}
            assertEquals(original,pending.todos.single());assertEquals(b.first.uid,pending.changes.single().proposer_id)
            owner.resolve(group.group.id,pending.changes.single(),true)
            val approved=right.awaitSnapshot{it.changes.any{r->r.id==id && r.status=="approved"} && it.todos.singleOrNull()==changed}
            assertEquals(a.first.uid,approved.changes.single().resolved_by);assertNotNull(approved.changes.single().resolved_at)
            val rejectId=UUID.randomUUID().toString()
            member.propose(ChangeSubmission(group.group.id,rejectId,original.id,changed.changeFields(),changed.copy(title="거절할 내용").changeFields(),""))
            val toReject=left.awaitSnapshot{it.changes.any{r->r.id==rejectId && r.status=="pending"}}.changes.first{it.id==rejectId}
            owner.resolve(group.group.id,toReject,false)
            val rejected=right.awaitSnapshot{it.changes.any{r->r.id==rejectId && r.status=="rejected"}}
            assertEquals(changed,rejected.todos.single())
        } finally {scope.coroutineContext.job.cancelAndJoin()}
    }
    @Test fun outsiderCannotReadOrReplaceMembership() = runBlocking {
        val (_,_,repo)=client(); val g=repo.saveSetup(seed()); val (other,db,_)=client()
        assertTrue(runCatching { Tasks.await(db.document("groups/${g.group.id}").get(Source.SERVER),10,TimeUnit.SECONDS) }.isFailure)
        assertTrue(runCatching { Tasks.await(db.document("groups/${g.group.id}/members/${other.uid}").set(
            mapOf("group_id" to g.group.id,"user_id" to other.uid,"role" to "leader","joined_at" to FieldValue.serverTimestamp())),10,TimeUnit.SECONDS) }.isFailure)
    }
    @Test fun careRequestAndPersonalInboxSyncWithoutRefresh() = runBlocking {
        val (owner,ownerDb,ownerRepo)=client();val group=ownerRepo.saveSetup(seed())
        val ownerFn=com.google.firebase.functions.FirebaseFunctions.getInstance(ownerDb.app,"asia-northeast3")
        val invite=FirebaseGroupInviteRepository(ownerFn).manage(group.group.id,"issue",UUID.randomUUID().toString())!!
        val (member,memberDb,memberRepo)=client();val memberFn=com.google.firebase.functions.FirebaseFunctions.getInstance(memberDb.app,"asia-northeast3")
        val joiner=FirebaseGroupInviteRepository(memberFn)
        joiner.join(invite.code,joiner.preview(invite.code),"멤버",UUID.randomUUID().toString())
        val a=FirebaseCareInboxRepository(owner.uid,group.group.id,ownerDb,ownerFn)
        val b=FirebaseCareInboxRepository(member.uid,group.group.id,memberDb,memberFn)
        val seenA=MutableStateFlow(CareInboxData());val seenB=MutableStateFlow(CareInboxData())
        val ja=launch{a.observe(50).filterNot{it.fromCache}.collect{seenA.value=it.value}}
        val jb=launch{b.observe(50).filterNot{it.fromCache}.collect{seenB.value=it.value}}
        try {
            val request=CareRequest(id=UUID.randomUUID().toString(),group_id=group.group.id,from_user_id=owner.uid,to_user_id=member.uid,
                content="산책 부탁해요",todo_id=group.todos.single().id,occurrence_day=group.day)
            a.send(request)
            val received=withTimeout(30000){seenB.first{d->d.requests.any{it.id==request.id}&&d.notifications.any{it.ref_id==request.id}}}
            val notice=received.notifications.first{it.ref_id==request.id};assertFalse(notice.is_read)
            b.markRead(notice.id);withTimeout(20000){seenB.first{d->d.notifications.any{it.id==notice.id&&it.is_read}}}
            b.respond(request.id,true)
            withTimeout(30000){seenA.first{d->d.requests.any{it.id==request.id&&it.status=="accepted"}&&d.notifications.any{it.ref_id==request.id&&it.type=="care_result"}}}
            assertTrue(memberRepo.load()!!.logs.isEmpty())
            assertTrue(runCatching{a.respond(request.id,false)}.isFailure)
            a.send(request);b.respond(request.id,true)
            assertEquals(1,b.observe(50).first{!it.fromCache}.value.notifications.count{it.ref_id==request.id})
        } finally {ja.cancelAndJoin();jb.cancelAndJoin()}
        Unit
    }

}
