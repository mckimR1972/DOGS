package com.teamdogs.dogs

import com.teamdogs.dogs.group.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*

@OptIn(ExperimentalCoroutinesApi::class)
class GroupManagementViewModelTest {
    private val dispatcher=StandardTestDispatcher()
    @Before fun setup(){Dispatchers.setMain(dispatcher)}
    @After fun cleanup(){Dispatchers.resetMain()}
    private class Fake:GroupMembershipRepository {
        val ids=mutableListOf<String>();var fail=false
        override suspend fun change(groupId:String,action:String,targetUid:String?,closeIfLast:Boolean,operationId:String){
            ids+=operationId;delay(10);if(fail)error("network")
        }
    }
    @Test fun doubleTapMakesOneMutation()=runTest(dispatcher){
        val repo=Fake();val vm=GroupManagementViewModel(repo);var successes=0
        vm.change("g","leave",null,false){successes++};vm.change("g","leave",null,false){successes++}
        advanceUntilIdle();assertEquals(1,repo.ids.size);assertEquals(1,successes)
    }
    @Test fun responseLossRetainsOperationIdUntilSuccess()=runTest(dispatcher){
        val repo=Fake();repo.fail=true;val vm=GroupManagementViewModel(repo);var done=false
        vm.change("g","transfer","other",false){done=true};advanceUntilIdle();assertFalse(done);assertNotNull(vm.state.value.error)
        repo.fail=false;vm.change("g","transfer","other",false){done=true};advanceUntilIdle()
        assertEquals(repo.ids[0],repo.ids[1]);assertTrue(done)
        vm.change("g","transfer","other",false){};advanceUntilIdle();assertNotEquals(repo.ids[1],repo.ids[2])
    }
    @Test fun differentTargetStartsNewOperation()=runTest(dispatcher){
        val repo=Fake();repo.fail=true;val vm=GroupManagementViewModel(repo)
        vm.change("g","transfer","a",false){};advanceUntilIdle()
        vm.change("g","transfer","b",false){};advanceUntilIdle();assertNotEquals(repo.ids[0],repo.ids[1])
    }
}
