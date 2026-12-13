package com.teamdogs.dogs

import com.teamdogs.dogs.group.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*

@OptIn(ExperimentalCoroutinesApi::class)
class GroupInviteViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    @Before fun setup() { Dispatchers.setMain(dispatcher) }
    @After fun cleanup() { Dispatchers.resetMain() }
    private class Fake : GroupInviteRepository {
        var fail = false
        var joins = 0
        val operations = mutableListOf<String>()
        override suspend fun preview(code: String): InvitePreview { delay(10); return InvitePreview("g", "우리집") }
        override suspend fun join(code: String, preview: InvitePreview, name: String, operationId: String) { delay(10); joins++ }
        override suspend fun manage(groupId: String, action: String, operationId: String): GroupInvite? {
            operations += operationId; delay(10); if (fail) error("network")
            return if (action == "revoke") null else GroupInvite("ABCD2345", Long.MAX_VALUE)
        }
    }
    @Test fun pastedCodeNormalizesAndEditingInvalidatesPreview() = runTest(dispatcher) {
        val vm = GroupInviteViewModel(Fake()); vm.preview("abcd-2345"); advanceUntilIdle()
        assertEquals("ABCD2345", vm.state.value.checkedCode)
        vm.clearPreview(); assertNull(vm.state.value.preview)
    }
    @Test fun doubleJoinTapRunsOneRequest() = runTest(dispatcher) {
        val repo = Fake(); val vm = GroupInviteViewModel(repo); vm.preview("ABCD2345"); advanceUntilIdle()
        var finished = 0; vm.join("민지") { finished++ }; vm.join("민지") { finished++ }; advanceUntilIdle()
        assertEquals(1, repo.joins); assertEquals(1, finished)
    }
    @Test fun failedRotationHidesOldCodeAndRetriesSameOperation() = runTest(dispatcher) {
        val repo = Fake(); val vm = GroupInviteViewModel(repo); vm.manage("g", "get"); advanceUntilIdle()
        assertNotNull(vm.state.value.invite); repo.fail = true; vm.manage("g", "rotate"); advanceUntilIdle()
        assertNull(vm.state.value.invite); assertNotNull(vm.state.value.error)
        repo.fail = false; vm.manage("g", "rotate"); advanceUntilIdle()
        assertEquals(repo.operations[1], repo.operations[2]); assertNotNull(vm.state.value.invite)
    }
    @Test fun revocationClearsVisibleCode() = runTest(dispatcher) {
        val vm = GroupInviteViewModel(Fake()); vm.manage("g", "issue"); advanceUntilIdle()
        vm.manage("g", "revoke"); advanceUntilIdle(); assertNull(vm.state.value.invite)
    }
}
