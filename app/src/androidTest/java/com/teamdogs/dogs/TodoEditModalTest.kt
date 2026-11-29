package com.teamdogs.dogs

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import com.google.firebase.Timestamp
import com.teamdogs.dogs.group.*
import com.teamdogs.dogs.prototype.*
import com.teamdogs.dogs.ui.theme.DOGSTheme
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test

class TodoEditModalTest {
    @get:Rule val compose = createComposeRule()

    private val walk = CareTask("walk", "저녁 산책", "19:30", "bori", "공원 한 바퀴")
    private val initial = sampleCareState().copy(tasks = listOf(walk))
    private val controller = CareController(object : CareStore {
        private var state = initial
        override fun load() = state
        override fun save(state: CareState) { this.state = state }
    }, demo = false)

    private fun group(id: String = "family", leader: String = "me") = GroupSnapshot(
        User(id = "me"), Group(id = id, leader_id = leader), emptyList(), emptyList(),
        listOf(Todo(walk.id, id, walk.petId, walk.title, RepeatRule("weekly", listOf(2, 4)), walk.time)),
        emptyList(), initial.day,
    )

    private fun enterEditor() {
        compose.onNodeWithTag("tab-1").performClick()
        compose.onNodeWithContentDescription("저녁 산책 수정").performScrollTo().performClick()
    }

    @Test fun sampleLeaderEditsOnlyChosenTodoAndCanCancel() {
        compose.setContent { DOGSTheme {
            PrototypeApp("local", true, "", false, {}, {}, {}, suppliedController = controller)
        } }
        enterEditor()
        compose.onNodeWithTag("task-edit-title").assertTextContains(walk.title)
        compose.onNodeWithTag("task-edit-time").assertTextContains(walk.time)
        compose.onNodeWithTag("task-edit-pet-bori")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "선택됨"))
        compose.onNodeWithTag("task-edit-title").performTextReplacement("취소할 초안")
        compose.onNodeWithText("취소").performClick()
        compose.onNodeWithTag("task-edit-walk").performClick()
        compose.onNodeWithTag("task-edit-title").assertTextContains(walk.title)
        compose.onNodeWithTag("task-edit-time").performTextReplacement("25:99")
        compose.onNodeWithTag("task-edit-save").performClick()
        compose.onNodeWithText("시간을 24시간 형식(HH:mm)으로 입력해 주세요.").assertExists()
        compose.runOnIdle { assertEquals(walk, controller.state.tasks.single()) }
        compose.onNodeWithTag("task-edit-title").performTextReplacement("가족 산책")
        compose.onNodeWithTag("task-edit-time").performTextClearance()
        compose.onNodeWithTag("task-edit-common").performScrollTo().performClick()
        compose.onNodeWithTag("task-edit-save").performClick()
        compose.onNodeWithTag("task-edit-dialog").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(walk.copy(title = "가족 산책", time = "", petId = ""), controller.state.tasks.single())
        }
    }

    @Test fun cloudLeaderKeepsDraftAndOriginalAcrossRestoreAndRetriesAfterFailure() {
        val restore = StateRestorationTester(compose)
        val firstWrite = CompletableDeferred<Unit>()
        val writes = mutableListOf<CareTask>()
        restore.setContent { DOGSTheme {
            PrototypeApp("cloud", false, "", false, {}, {}, {}, suppliedController = controller, cloudGroup = group(),
                onEditTask = { original, title, time, petId ->
                    assertEquals(walk, original)
                    writes.add(original.copy(title = title, time = time, petId = petId))
                    if (writes.size == 1) firstWrite.await()
                })
        } }
        enterEditor()
        compose.onNodeWithText("반복 · 매주 화·목요일").assertExists()
        compose.onNodeWithTag("task-edit-title").performTextReplacement("가족 산책")
        compose.onNodeWithTag("task-edit-common").performScrollTo().performClick()
        compose.runOnIdle { controller.restore(initial.copy(tasks = listOf(walk.copy(title = "새로고침 결과")))) }
        restore.emulateSavedInstanceStateRestore()
        compose.onNodeWithTag("task-edit-title").assertTextContains("가족 산책")
        compose.onNodeWithTag("task-edit-save").performClick()
        compose.onNodeWithTag("task-edit-title").assertIsNotEnabled()
        compose.onNodeWithTag("task-edit-pet-bori").assertIsNotEnabled()
        compose.onNodeWithText("취소").assertIsNotEnabled()
        compose.onNodeWithTag("task-edit-save").assertIsNotEnabled()
        compose.runOnIdle { firstWrite.completeExceptionally(IllegalStateException("disconnected")) }
        compose.onNodeWithText("변경 내용을 저장하지 못했어요. 다시 시도해 주세요.").assertExists()
        compose.onNodeWithTag("task-edit-title").assertTextContains("가족 산책")
        compose.onNodeWithText("다시 시도").performClick()
        compose.onNodeWithTag("task-edit-dialog").assertDoesNotExist()
        val desired = walk.copy(title = "가족 산책", petId = "")
        compose.runOnIdle { assertEquals(listOf(desired, desired), writes) }
    }

    @Test fun switchingGroupsDropsDraftAndMemberCanOnlyToggle() {
        val activeGroup = mutableStateOf(group())
        var edited = false
        var toggled = ""
        compose.setContent { DOGSTheme {
            PrototypeApp("cloud", false, "", false, {}, {}, {}, suppliedController = controller, cloudGroup = activeGroup.value,
                onToggleTask = { toggled = it }, onEditTask = { _, _, _, _ -> edited = true })
        } }
        enterEditor()
        compose.onNodeWithTag("task-edit-title").performTextReplacement("이전 그룹의 초안")
        compose.runOnIdle { activeGroup.value = group(id = "other-family") }
        compose.onNodeWithTag("task-edit-dialog").assertDoesNotExist()
        compose.onNodeWithTag("task-edit-walk").performClick()
        compose.onNodeWithTag("task-edit-title").assertTextContains(walk.title)
        compose.runOnIdle { activeGroup.value = group(id = "other-family", leader = "other-user") }
        compose.onNodeWithTag("task-edit-dialog").assertDoesNotExist()
        compose.onNodeWithTag("task-edit-walk").assertDoesNotExist()
        compose.onNodeWithTag("task-walk").performScrollTo().performClick()
        compose.runOnIdle {
            assertFalse(edited)
            assertEquals(walk.id, toggled)
        }
    }

    @Test fun completedTodayOpensLiveScheduleAndLeavesTheHistoryEntryIntact() {
        val today = Group().today()
        val yesterday = java.time.LocalDate.parse(today).minusDays(1).toString()
        val source = group().let { it.copy(day = today, todos = it.todos.map { t -> t.copy(title = "현재 일정", note = walk.note) }) }
        val snapshot = mutableStateOf(source)
        val entry = CareHistoryItem("log", "완료 당시 이름", "kong", "me", Timestamp.now(), today, walk.id)
        val displayed = mutableStateOf(entry)
        val selectedDay = mutableStateOf(today)
        var savedOriginal: CareTask? = null
        controller.restore(initial.copy(tasks = listOf(walk.copy(done = true))))
        compose.setContent { DOGSTheme {
            PrototypeApp("cloud", false, "", false, {}, {}, {}, suppliedController = controller, cloudGroup = snapshot.value,
                careHistoryContent = { _, compact, edit ->
                    CompletedTodoEditAction(snapshot.value, displayed.value, selectedDay.value, compact, true, edit)
                }, onEditTask = { original, _, _, _ -> savedOriginal = original })
        } }
        compose.onNodeWithText("반복 일정 수정").assertDoesNotExist()
        compose.onNodeWithTag("tab-1").performClick()
        compose.onNodeWithTag("task-edit-walk").assertDoesNotExist()
        compose.onNodeWithText("반복 일정 수정").performScrollTo().performClick()
        compose.onNodeWithTag("task-edit-title").assertTextContains("현재 일정")
        compose.onNodeWithTag("task-edit-pet-bori")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "선택됨"))
        compose.onNodeWithTag("task-edit-save").performClick()
        compose.runOnIdle {
            assertEquals(walk.copy(title = "현재 일정", done = true), savedOriginal)
            assertEquals(entry, displayed.value)
            selectedDay.value = yesterday
            displayed.value = entry.copy(day = yesterday)
        }
        compose.onNodeWithText("반복 일정 수정").assertDoesNotExist()
        compose.runOnIdle { selectedDay.value = today; displayed.value = entry.copy(todoId = null) }
        compose.onNodeWithText("반복 일정 수정").assertDoesNotExist()
        compose.runOnIdle { displayed.value = entry; snapshot.value = source.copy(todos = emptyList()) }
        compose.onNodeWithText("반복 일정 수정").assertDoesNotExist()
        compose.runOnIdle { snapshot.value = source.copy(group = source.group.copy(leader_id = "other")) }
        compose.onNodeWithText("반복 일정 수정").assertDoesNotExist()
    }
}
