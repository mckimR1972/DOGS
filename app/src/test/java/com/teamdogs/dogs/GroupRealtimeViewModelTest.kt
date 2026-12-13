package com.teamdogs.dogs

import com.teamdogs.dogs.group.*
import com.teamdogs.dogs.prototype.CareState
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class GroupRealtimeViewModelTest {
    private val dispatcher=StandardTestDispatcher()
    @Before fun setup(){Dispatchers.setMain(dispatcher)}
    @After fun cleanup(){Dispatchers.resetMain()}
    private fun snapshot()=GroupSnapshot(User(id="me"),Group(id="g",leader_id="me"),emptyList(),emptyList(),
        listOf(Todo(id="t",group_id="g",title="급여")),emptyList(),"2026-11-29")
    private class Fake:GroupLiveRepository {
        val events=MutableSharedFlow<GroupUpdate>(extraBufferCapacity=8)
        var active=0;var starts=0;var failure=false
        val writes=mutableListOf<Boolean>()
        override fun observe()=flow {
            active++;starts++
            try { if(failure){failure=false;error("disconnected")};emitAll(events) } finally {active--}
        }
        override suspend fun saveSetup(state:CareState):GroupSnapshot=error("unused")
        var dogError:Exception?=null;var dogCalls=0
        var whileDeleting:(suspend ()->Unit)?=null
        override suspend fun saveDog(dog:Dog){dogCalls++;dogError?.let{throw it}}
        override suspend fun addDog(dog:Dog){}
        override suspend fun updateMyName(groupId:String,name:String){}
        override suspend fun deleteDog(groupId:String,dogId:String){dogCalls++;whileDeleting?.invoke();dogError?.let{throw it}}
        override suspend fun setCompleted(groupId:String,todoId:String,day:String,completed:Boolean){writes+=completed;delay(100)}
    }
    private fun withDogs(vararg ids:String)=snapshot().copy(dogs=ids.map{Dog(id=it,group_id="g",name=it)})
    @Test fun writeReportsSuccessOrTheFailureSentenceExactlyOnce()=runTest(dispatcher){
        val repo=Fake();val vm=GroupViewModel(repo);vm.start();runCurrent()
        repo.events.emit(GroupUpdate(withDogs("d")));runCurrent()
        val results=mutableListOf<String?>()
        vm.saveDog(Dog(id="d")){results+=it?.korean};runCurrent()
        assertEquals(listOf<String?>(null),results);assertNull(vm.state.value.error)
        repo.dogError=UserFacingException(LocalizedMessage("이름을 다시 확인해 주세요.","Check the name."))
        vm.saveDog(Dog(id="d")){results+=it?.korean};runCurrent()
        assertEquals(listOf(null,"이름을 다시 확인해 주세요."),results)
        assertEquals("이름을 다시 확인해 주세요.",vm.state.value.error?.korean)
        assertEquals("Check the name.",vm.state.value.error?.text(useEnglish=true));assertFalse(vm.state.value.busy)
        // The next live snapshot clears the screen-wide error; the sentence already handed to the dialog is what stays.
        repo.events.emit(GroupUpdate(withDogs("d","e")));runCurrent()
        assertNull(vm.state.value.error);assertEquals(2,results.size)
        vm.stop();runCurrent()
    }
    @Test fun writeWhileReconnectingIsRefusedWithoutCallingTheServer()=runTest(dispatcher){
        val repo=Fake();val vm=GroupViewModel(repo);vm.start();runCurrent()
        repo.events.emit(GroupUpdate(withDogs("d"),fromCache=true));runCurrent()
        val results=mutableListOf<String?>()
        vm.saveDog(Dog(id="d")){results+=it?.korean};runCurrent()
        assertEquals(0,repo.dogCalls);assertEquals(1,results.size);assertNotNull(results.single())
        vm.stop();runCurrent()
    }
    @Test fun deleteThatFailsAfterTheServerAlreadyRemovedTheDogCountsAsDone()=runTest(dispatcher){
        val repo=Fake();val vm=GroupViewModel(repo);vm.start();runCurrent()
        repo.events.emit(GroupUpdate(withDogs("d","e")));runCurrent()
        val results=mutableListOf<String?>()
        repo.dogError=UserFacingException(LocalizedMessage("삭제하지 못했어요.","Could not remove."))
        // The server's list without the dog arrives while the call is still out; the error answer comes after it.
        repo.whileDeleting={repo.events.emit(GroupUpdate(withDogs("e")));delay(10)}
        vm.deleteDog("g","d"){results+=it?.korean};advanceTimeBy(11);runCurrent()
        assertEquals(listOf<String?>(null),results);assertNull(vm.state.value.error);assertFalse(vm.state.value.busy)
        vm.stop();runCurrent()
    }
    @Test fun deleteFailureIsReportedWhileTheDogIsStillThereOrOnlyTheCacheLostIt()=runTest(dispatcher){
        val repo=Fake();val vm=GroupViewModel(repo);vm.start();runCurrent()
        repo.events.emit(GroupUpdate(withDogs("d","e")));runCurrent()
        val results=mutableListOf<String?>()
        repo.dogError=UserFacingException(LocalizedMessage("삭제하지 못했어요.","Could not remove."))
        vm.deleteDog("g","d"){results+=it?.korean};runCurrent()
        assertEquals(listOf<String?>("삭제하지 못했어요."),results)
        // Error first, server list second: the screen-wide error leaves with the snapshot that confirms the delete.
        repo.events.emit(GroupUpdate(withDogs("e")));runCurrent();assertNull(vm.state.value.error)
        // A cached list that lacks the dog proves nothing about the server.
        repo.events.emit(GroupUpdate(withDogs("d","e")));runCurrent()
        repo.whileDeleting={repo.events.emit(GroupUpdate(withDogs("e"),fromCache=true));delay(10)}
        vm.deleteDog("g","d"){results+=it?.korean};advanceTimeBy(11);runCurrent()
        assertEquals(listOf<String?>("삭제하지 못했어요.","삭제하지 못했어요."),results)
        vm.stop();runCurrent()
    }
    @Test fun receivesRemoteChangesAndStopsAllSubscriptionsOnBackground()=runTest(dispatcher){
        val repo=Fake();val vm=GroupViewModel(repo)
        vm.start();vm.start();runCurrent();assertEquals(1,repo.active)
        repo.events.emit(GroupUpdate(snapshot()));runCurrent();assertTrue(vm.state.value.initialized)
        val done=snapshot().copy(logs=listOf(TodoLog(id="l",todo_id="t",done_by="family")))
        repo.events.emit(GroupUpdate(done));runCurrent();assertEquals(done,vm.state.value.snapshot)
        vm.stop();vm.refresh();runCurrent();assertEquals(0,repo.active);assertTrue(vm.state.value.syncing)
        vm.start();runCurrent();assertEquals(1,repo.active);assertEquals(2,repo.starts)
        vm.stop();runCurrent()
    }
    @Test fun explicitCompleteIntentCannotUndoFreshRemoteCompletionAndDoubleTapIsSingleFlight()=runTest(dispatcher){
        val repo=Fake();val vm=GroupViewModel(repo);vm.start();runCurrent()
        repo.events.emit(GroupUpdate(snapshot().copy(logs=listOf(TodoLog(todo_id="t",done_by="family")))));runCurrent()
        vm.complete("g","2026-11-29","t",true);vm.complete("g","2026-11-29","t",true);runCurrent()
        assertEquals(listOf(true),repo.writes);assertTrue(vm.state.value.busy)
        repo.events.emit(GroupUpdate(snapshot()));runCurrent();assertTrue(vm.state.value.busy)
        advanceTimeBy(101);runCurrent();assertFalse(vm.state.value.busy);vm.stop();runCurrent()
    }
    @Test fun cachedDataBlocksWritesAndOldGroupOrDayActionsAreIgnored()=runTest(dispatcher){
        val repo=Fake();val vm=GroupViewModel(repo);vm.start();runCurrent()
        repo.events.emit(GroupUpdate(snapshot(),fromCache=true));runCurrent()
        vm.complete("g","2026-11-29","t",true);runCurrent();assertTrue(repo.writes.isEmpty())
        repo.events.emit(GroupUpdate(snapshot()));runCurrent()
        vm.complete("old","2026-11-29","t",true);vm.complete("g","2026-11-28","t",true)
        runCurrent();assertTrue(repo.writes.isEmpty());vm.stop();runCurrent()
    }
    @Test fun listenerFailureRetriesWithoutRefreshAndRefreshNeverDuplicatesCollectors()=runTest(dispatcher){
        val repo=Fake();repo.failure=true;val vm=GroupViewModel(repo);vm.start();runCurrent()
        assertNotNull(vm.state.value.error);advanceTimeBy(1_001);runCurrent();assertEquals(1,repo.active)
        repo.events.emit(GroupUpdate(snapshot()));runCurrent();assertNull(vm.state.value.error)
        vm.refresh();vm.refresh();runCurrent();assertEquals(1,repo.active)
        repo.events.emit(GroupUpdate(null));runCurrent();assertNull(vm.state.value.snapshot);assertTrue(vm.state.value.initialized)
        vm.stop();runCurrent()
    }
    @Test fun reconnectKeepsCurrentScreenButSwitchingGroupsClearsPreviousData()=runTest(dispatcher){
        val repo=Fake();val vm=GroupViewModel(repo);vm.start();runCurrent()
        repo.events.emit(GroupUpdate(snapshot()));runCurrent()
        repo.events.emit(GroupUpdate(null,loading=true,groupId="g"));runCurrent()
        assertEquals(snapshot(),vm.state.value.snapshot);assertTrue(vm.state.value.initialized);assertTrue(vm.state.value.syncing)
        repo.events.emit(GroupUpdate(null,loading=true,groupId="other"));runCurrent()
        assertNull(vm.state.value.snapshot);assertFalse(vm.state.value.initialized)
        vm.stop();runCurrent()
    }
    @Test fun clockChangesDayOnlyAtGroupMidnight()=runTest(dispatcher){
        var instant=Instant.parse("2026-11-29T14:59:59Z")
        val days=mutableListOf<String>()
        val job=backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)){groupDays("Asia/Seoul"){instant}.collect{days+=it}}
        assertEquals(listOf("2026-11-29"),days)
        instant=instant.plusSeconds(1);advanceTimeBy(1_001);runCurrent()
        assertEquals(listOf("2026-11-29","2026-11-30"),days)
        advanceTimeBy(2_000);runCurrent();assertEquals(2,days.size);job.cancel()
    }
    @Test fun commonCompletedRecordKeepsOriginalTitleAndNullDogAfterScheduleRetagging() {
        val log=TodoLog("l","t","family",com.google.firebase.Timestamp(1L,0),"2026-11-29","공통 급여",null)
        val changed=Todo(id="t",title="이름 변경",dog_id="new-dog")
        val history=mergeCareHistory(listOf(log),emptyList(),mapOf("t" to changed),"2026-11-29")
        assertEquals("공통 급여",history.single().title);assertNull(history.single().dogId)
        assertEquals("family",history.single().actor)
    }
    private class HistoryFake:CareHistoryRepository {
        val streams=mutableMapOf<String,MutableSharedFlow<LiveValue<List<CareHistoryItem>>>>()
        val active=mutableSetOf<String>()
        override fun observeCareHistory(groupId:String,day:String,timezone:String)=flow {
            active+=day
            try{emitAll(streams.getOrPut(day){MutableSharedFlow(extraBufferCapacity=8)})}finally{active-=day}
        }
        override suspend fun saveCareRecord(record:CareRecord){}
        override suspend fun deleteCareRecord(groupId:String,id:String){}
        override suspend fun setCompleted(groupId:String,todoId:String,day:String,completed:Boolean){}
    }
    @Test fun historySwitchingDateAndStoppingDetachesPreviousListeners()=runTest(dispatcher){
        val repo=HistoryFake();val vm=CareHistoryViewModel(repo,Group(id="g"));vm.start();runCurrent()
        vm.selectDay("2026-11-28");runCurrent();assertEquals(setOf("2026-11-28"),repo.active)
        repo.streams.getValue("2026-11-28").emit(LiveValue(emptyList(),false));runCurrent()
        assertFalse(vm.state.value.loading);assertFalse(vm.state.value.syncing)
        vm.selectDay("2026-11-27");runCurrent();assertEquals(setOf("2026-11-27"),repo.active)
        vm.stop();vm.selectDay("2026-11-26");vm.refresh();runCurrent();assertTrue(repo.active.isEmpty())
    }
}
