package com.teamdogs.dogs

import com.teamdogs.dogs.group.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*

@OptIn(ExperimentalCoroutinesApi::class)
class TodoChangeViewModelTest {
    private val dispatcher=StandardTestDispatcher()
    @Before fun setup(){Dispatchers.setMain(dispatcher)}
    @After fun cleanup(){Dispatchers.resetMain()}
    private val todo=Todo("t","g",null,"산책",RepeatRule(),"","owner","메모")
    private val request=ChangeRequest(id="r",todo_id="t",proposer_id="me",payload=todo.copy(title="급여").changeFields(),base=todo.changeFields())
    private fun snapshot(leader:Boolean=false)=GroupSnapshot(User(id="me"),Group(id="g",leader_id=if(leader)"me" else "owner"),
        listOf(GroupMember(group_id="g",user_id="me")),emptyList(),listOf(todo),emptyList(),"2026-11-29",changes=listOf(request))
    private class Fake:TodoChangeRepository {
        val submissions=mutableListOf<ChangeSubmission>();val decisions=mutableListOf<Boolean>();var fail=false;var status="approved"
        override suspend fun propose(request:ChangeSubmission):String {submissions+=request;delay(10);if(fail)error("offline");return "pending"}
        override suspend fun resolve(groupId:String,request:ChangeRequest,approve:Boolean):String {decisions+=approve;delay(10);return status}
    }
    @Test fun duplicateTapSendsOneProposalAndKeepsBaseline(){runTest(dispatcher){
        val repo=Fake();val vm=TodoChangeViewModel(repo);var success=0;val edited=todo.copy(title="저녁 산책")
        vm.propose(snapshot(),todo,edited,"사유"){success++};vm.propose(snapshot(),todo,edited,"사유"){success++}
        advanceUntilIdle();assertEquals(1,repo.submissions.size);assertEquals(1,success)
        assertEquals(todo.changeFields(),repo.submissions.single().base);assertEquals(edited.changeFields(),repo.submissions.single().payload)
    }}
    @Test fun retryReusesRequestIdButChangedDraftGetsNewId(){runTest(dispatcher){
        val repo=Fake();repo.fail=true;val vm=TodoChangeViewModel(repo);val edited=todo.copy(title="새 산책")
        vm.propose(snapshot(),todo,edited,""){};advanceUntilIdle();assertNotNull(vm.state.value.error)
        repo.fail=false;vm.propose(snapshot(),todo,edited,""){};advanceUntilIdle()
        assertEquals(repo.submissions[0].requestId,repo.submissions[1].requestId)
        vm.propose(snapshot(),todo,edited.copy(due_at="19:00"),""){};advanceUntilIdle()
        assertNotEquals(repo.submissions[1].requestId,repo.submissions[2].requestId)
    }}
    @Test fun leaderStaleAndUnchangedSubmissionsAreRejectedLocally(){runTest(dispatcher){
        val repo=Fake();val vm=TodoChangeViewModel(repo)
        vm.propose(snapshot(true),todo,todo.copy(title="제안"),""){}
        vm.propose(snapshot().copy(todos=listOf(todo.copy(title="수정됨"))),todo,todo.copy(title="제안"),""){}
        vm.propose(snapshot(),todo,todo,""){}
        advanceUntilIdle();assertTrue(repo.submissions.isEmpty());assertNotNull(vm.state.value.error)
    }}
    @Test fun memberCannotResolveAndRepeatedLeaderTapIsSingleFlight(){runTest(dispatcher){
        val repo=Fake();val vm=TodoChangeViewModel(repo)
        vm.resolve(snapshot(),request,true){};advanceUntilIdle();assertTrue(repo.decisions.isEmpty())
        vm.resolve(snapshot(true),request,true){};vm.resolve(snapshot(true),request,false){}
        advanceUntilIdle();assertEquals(listOf(true),repo.decisions);assertEquals("승인했어요. 일정에 반영됐어요.",vm.state.value.message?.text(useEnglish=false))
        assertEquals("Approved. Schedule updated.",vm.state.value.message?.text(useEnglish=true))
    }}
    @Test fun conflictingApprovalIsReportedAsNotApplied(){runTest(dispatcher){
        val repo=Fake();repo.status="conflict";val vm=TodoChangeViewModel(repo)
        vm.resolve(snapshot(true),request,true){};advanceUntilIdle()
        assertTrue(vm.state.value.message!!.korean.contains("적용하지 않았어요"));assertFalse(vm.state.value.busy)
    }}
    @Test fun firestoreNumericWeekdaysRoundTripAndDoNotChangeCommonTag(){
        val source=todo.copy(repeat_rule=RepeatRule("weekly",listOf(3,1)))
        val fields=source.changeFields();val parsed=fields.changeTodo()
        assertEquals(listOf(1,3),parsed.repeat_rule.weekdays);assertNull(parsed.dog_id);assertEquals(source.title,parsed.title)
    }
}
