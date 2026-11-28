package com.teamdogs.dogs

import com.teamdogs.dogs.group.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*
import java.time.LocalDate

@OptIn(ExperimentalCoroutinesApi::class)
class TodoEditorViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    @Before fun setup() { Dispatchers.setMain(dispatcher) }
    @After fun cleanup() { Dispatchers.resetMain() }
    private val todo = Todo("t","g",null,"산책",RepeatRule("weekly",listOf(1,3)),"","original-owner","메모")
    private fun snapshot(leader: Boolean = true) = GroupSnapshot(User(id="me"),Group(id="g",leader_id=if(leader) "me" else "other"),
        emptyList(),emptyList(),listOf(todo),emptyList(),"2026-11-29")
    private class Fake : TodoRepository {
        val created=mutableListOf<Todo>();val updated=mutableListOf<Todo>();val deleted=mutableListOf<String>();var fail=false
        override suspend fun saveTodo(todo: Todo) { created+=todo;delay(10);if(fail)error("offline") }
        override suspend fun updateTodo(todo: Todo) { updated+=todo;delay(10);if(fail)error("offline") }
        override suspend fun deleteTodo(groupId: String,todoId: String) { deleted+=todoId;delay(10) }
    }
    @Test fun editIsSingleFlightAndPreservesOriginalCreatorAndNote() = runTest(dispatcher) {
        val repo=Fake();val vm=TodoEditorViewModel(repo);var successes=0
        val edit=todo.copy(title="저녁 산책",repeat_rule=RepeatRule())
        vm.save(snapshot(),edit,false){successes++};vm.save(snapshot(),edit,false){successes++}
        advanceUntilIdle();assertEquals(listOf(edit),repo.updated);assertEquals(1,successes)
        assertTrue(repo.created.isEmpty());assertFalse(vm.state.value.saving)
    }
    @Test fun failedCreationRetainsIdForRetryAndDoesNotFinishEarly() = runTest(dispatcher) {
        val repo=Fake();repo.fail=true;val vm=TodoEditorViewModel(repo);var finished=false
        val new=todo.copy(id="new",created_by="me")
        vm.save(snapshot(),new,true){finished=true};advanceUntilIdle()
        assertFalse(finished);assertNotNull(vm.state.value.error)
        repo.fail=false;vm.save(snapshot(),new,true){finished=true};advanceUntilIdle()
        assertTrue(finished);assertEquals(listOf("new","new"),repo.created.map { it.id })
    }
    @Test fun memberCannotSaveOrDeleteAndEmptyWeeklySelectionIsRejected() = runTest(dispatcher) {
        val repo=Fake();val vm=TodoEditorViewModel(repo)
        vm.save(snapshot(false),todo,false){};vm.delete(snapshot(false),todo){}
        vm.save(snapshot(),todo.copy(repeat_rule=RepeatRule("weekly",emptyList())),false){}
        advanceUntilIdle();assertTrue(repo.updated.isEmpty());assertTrue(repo.deleted.isEmpty());assertNotNull(vm.state.value.error)
    }
    @Test fun weeklyScheduleAppearsOnlyOnSelectedDaysAndDailyHasNoWeekdayRestriction() {
        assertTrue(todo.isDue(LocalDate.of(2026,11,30))) // Monday
        assertFalse(todo.isDue(LocalDate.of(2026,12,1)))
        assertTrue(todo.isDue(LocalDate.of(2026,12,2)))
        assertTrue(todo.copy(repeat_rule=RepeatRule()).isDue(LocalDate.of(2026,12,1)))
        assertFalse(validTodoInput(todo.copy(repeat_rule=RepeatRule("weekly",listOf(1,1)))))
    }
}
