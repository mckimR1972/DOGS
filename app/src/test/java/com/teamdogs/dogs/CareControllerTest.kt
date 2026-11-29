package com.teamdogs.dogs

import com.teamdogs.dogs.prototype.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class MemoryCareStore(var value: CareState? = null) : CareStore {
    override fun load() = value
    override fun save(state: CareState) { value = state }
}

class CareControllerTest {
    @Test fun editKeepsTheCurrentCompletionAndOtherTasksDuringAWrite() = runBlocking {
        val memory = MemoryCareStore(sampleCareState())
        val started = CompletableDeferred<Unit>()
        val resumeWrite = CompletableDeferred<Unit>()
        val store = object : CareStore by memory {
            override suspend fun saveConfirmed(state: CareState) {
                started.complete(Unit)
                resumeWrite.await()
                memory.save(state)
            }
        }
        val controller = CareController(store, true)
        val original = controller.state.tasks.first { it.petId == "bori" }
        val edit = launch { controller.editTask(original, " 긴 산책 ", "", "") }
        started.await()
        controller.toggle(original.id)
        controller.addTask("간식", "", "kong")
        val before = controller.state
        resumeWrite.complete(Unit)
        edit.join()
        val expected = before.tasks.map { if (it.id == original.id) it.copy(title = "긴 산책", time = "", petId = "") else it }
        assertEquals(expected, controller.state.tasks)
        assertEquals(controller.state, CareController(store, true).state)
        controller.editTask(original, "긴 산책", "", "")
        assertEquals(expected, controller.state.tasks)
    }

    @Test fun editPreservesFailedDraftTargetsAndRejectsConflicts() = runBlocking {
        val memory = MemoryCareStore(sampleCareState())
        var failWrite = true
        val store = object : CareStore by memory {
            override suspend fun saveConfirmed(state: CareState) {
                memory.save(state)
                if (failWrite) throw TodoEditException("저장 실패")
            }
        }
        val controller = CareController(store, true)
        val before = controller.state
        val original = before.tasks.first()
        assertTrue(runCatching { controller.editTask(original, "새 이름", "", "bori") }.exceptionOrNull() is TodoEditException)
        assertEquals(before, controller.state)
        assertEquals(before, memory.load())
        failWrite = false
        controller.editTask(original, "새 이름", original.time, original.petId)
        controller.editTask(original, original.title, "", "bori")
        val saved = controller.state
        assertEquals(original.copy(title = "새 이름", time = "", petId = "bori"), saved.tasks.first())
        assertTrue(runCatching { controller.editTask(original, "충돌", "", "bori") }.exceptionOrNull() is TodoEditException)
        assertTrue(runCatching { controller.editTask(saved.tasks.first(), "새 이름", "25:00", "bori") }.isFailure)
        assertTrue(runCatching { controller.editTask(saved.tasks.first(), "새 이름", "", "missing") }.isFailure)
        assertTrue(runCatching { controller.editTask(original.copy(id = "deleted"), "새 이름", "", "") }.isFailure)
        assertEquals(saved, memory.load())
        assertEquals(saved, controller.state)
    }

    @Test fun completionCanBeUndoneAndRestored() {
        val store = MemoryCareStore()
        val controller = CareController(store, true)
        controller.toggle("dinner")
        assertEquals(5, controller.state.tasks.count { it.done })
        val restored = CareController(store, true)
        assertTrue(restored.state.tasks.first { it.id == "dinner" }.done)
        restored.toggle("dinner")
        assertEquals(4, restored.state.tasks.count { it.done })
    }
    @Test fun invalidTaskDoesNotMutateStore() {
        val controller = CareController(MemoryCareStore(), true)
        val before = controller.state
        assertFalse(controller.addTask("", "19:00", "kong"))
        assertFalse(controller.addTask("산책", "25:00", "kong"))
        assertFalse(controller.addTask("산책", "10:99", "kong"))
        assertFalse(controller.addTask("산책", "10:30", "missing"))
        assertEquals(before, controller.state)
        assertTrue(controller.addTask("간식", "14:30", "kong"))
        assertEquals(7, controller.state.tasks.size)
    }
    @Test fun newUserDoesNotInheritDemoAndCanSkipStarterTasks() {
        val real = CareController(MemoryCareStore(), false)
        assertFalse(real.state.ready)
        assertTrue(real.state.tasks.isEmpty())
        assertFalse(real.completeSetup("", "우리집", "초코", "", emptySet()))
        assertTrue(real.completeSetup("민지", "우리집", "초코", "", emptySet()))
        assertEquals("초코", real.state.pets.single().name)
        assertTrue(real.state.tasks.isEmpty())
    }
    @Test fun onlySelectedStarterTasksAreCreated() {
        val controller = CareController(MemoryCareStore(), false)
        controller.completeSetup("민지", "우리집", "초코", "", setOf("산책"))
        assertEquals("산책", controller.state.tasks.single().title)
        assertEquals(controller.state.pets.single().id, controller.state.tasks.single().petId)
    }
    @Test fun newDayClearsCompletionButKeepsTasks() {
        val store = MemoryCareStore(sampleCareState().copy(day = "2020-01-01"))
        val controller = CareController(store, true)
        assertEquals(6, controller.state.tasks.size)
        assertEquals(0, controller.state.tasks.count { it.done })
    }
    @Test fun reopeningSetupPreservesExistingPetsAndTheirTasks() {
        val controller = CareController(MemoryCareStore(), true)
        controller.startSetup()
        controller.completeSetup("민지", "우리집", "콩이", "", emptySet())
        assertTrue(controller.state.tasks.all { task -> controller.state.pets.any { it.id == task.petId } })
    }
}
