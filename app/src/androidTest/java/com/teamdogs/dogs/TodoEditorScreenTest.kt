package com.teamdogs.dogs

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.teamdogs.dogs.group.*
import com.teamdogs.dogs.prototype.*
import com.teamdogs.dogs.ui.theme.DOGSTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class TodoEditorScreenTest {
    @get:Rule val compose=createComposeRule()
    private val todo=Todo("t","g",null,"산책",RepeatRule("weekly",listOf(1,3)),"19:00","original","기존 메모")
    @Test fun weeklyCreationRequiresDaysAndAllowsUnscheduledCommonTask() {
        var saved:Todo?=null
        compose.setContent { DOGSTheme { TodoEditorDialog(todo.copy(title="",due_at="",repeat_rule=RepeatRule()),true,emptyList(),TodoEditorState(),{}, {saved=it},{}) } }
        compose.onNodeWithTag("todo-title").performTextInput("간식")
        compose.onNodeWithText("요일 선택").performScrollTo().performClick()
        compose.onNodeWithText("할 일 저장").performClick()
        assertNull(saved)
        compose.onNodeWithTag("todo-error").performScrollTo().assertTextEquals("반복할 요일을 한 개 이상 선택해 주세요.")
        compose.onNodeWithTag("todo-weekday-1").performScrollTo().performClick()
        compose.onNodeWithTag("todo-weekday-3").performScrollTo().performClick()
        compose.onNodeWithText("할 일 저장").performClick()
        assertEquals(listOf(1,3),saved!!.repeat_rule.weekdays);assertEquals("",saved!!.due_at);assertNull(saved!!.dog_id)
    }
    @Test fun editPrefillsWeeklyScheduleAndSwitchingToDailyClearsWeekdays() {
        var saved:Todo?=null
        compose.setContent { DOGSTheme { TodoEditorDialog(todo,false,emptyList(),TodoEditorState(),{}, {saved=it},{}) } }
        compose.onNodeWithTag("todo-weekday-1").performScrollTo().assertIsSelected()
        compose.onNodeWithTag("todo-weekday-3").assertIsSelected()
        compose.onNodeWithText("매일").performScrollTo().performClick()
        compose.onNodeWithTag("todo-title").performScrollTo().performTextReplacement("저녁 산책")
        compose.onNodeWithText("할 일 저장").performClick()
        assertEquals(todo.copy(title="저녁 산책",repeat_rule=RepeatRule()),saved)
    }
    @Test fun invalidTimeDoesNotSaveAndRetainsInput() {
        var saved:Todo?=null
        compose.setContent { DOGSTheme { TodoEditorDialog(todo,false,emptyList(),TodoEditorState(),{}, {saved=it},{}) } }
        compose.onNodeWithTag("todo-time").performScrollTo().performTextReplacement("25:90")
        compose.onNodeWithText("할 일 저장").performClick()
        assertNull(saved);compose.onNodeWithTag("todo-error").performScrollTo().assertTextEquals("시간을 HH:mm 형식으로 입력하거나 비워 주세요.")
        compose.onNodeWithTag("todo-title").performScrollTo().assertTextContains("산책")
    }
    @Test fun deletionRequiresConfirmationAndExplainsHistoryRetention() {
        var calls=0
        compose.setContent { DOGSTheme { TodoEditorDialog(todo,false,emptyList(),TodoEditorState(),{}, {},{calls++}) } }
        compose.onNodeWithText("일정 삭제").performScrollTo().performClick();assertEquals(0,calls)
        compose.onNodeWithText("‘산책’ 반복 일정이 삭제돼요. 이미 남긴 돌봄 기록은 유지돼요.").assertExists()
        compose.onNodeWithTag("cancel-todo-delete").performClick();assertEquals(0,calls)
        compose.onNodeWithText("일정 삭제").performScrollTo().performClick()
        compose.onNodeWithText("삭제하기").performClick();assertEquals(1,calls)
    }
    @Test fun savingDisablesEditingDeletionAndDismiss() {
        compose.setContent { DOGSTheme { TodoEditorDialog(todo,false,emptyList(),TodoEditorState(saving=true),{}, {},{}) } }
        compose.onNodeWithTag("todo-title").assertIsNotEnabled()
        compose.onNodeWithText("저장 중…").assertIsNotEnabled()
        compose.onNodeWithText("일정 삭제").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("취소").assertIsNotEnabled()
    }
    @Test fun managementIncludesSchedulesNotDueToday() {
        var selected:Todo?=null
        val snapshot=GroupSnapshot(User(id="me"),Group(id="g",leader_id="me"),emptyList(),emptyList(),listOf(todo),emptyList(),"2026-11-29")
        compose.setContent { DOGSTheme { TodoManagementDialog(snapshot,{selected=it},{}) } }
        compose.onNodeWithText("월·수 반복 19:00").assertExists()
        compose.onNodeWithTag("manage-todo-t").performClick();assertEquals(todo,selected)
    }
    private fun showTodoTab(leader:Boolean,onAdd:(String)->Unit,onEdit:(String)->Unit,onManage:()->Unit,onToggle:(String)->Unit) {
        val group=GroupSnapshot(User(id="me"),Group(id="g",leader_id=if(leader) "me" else "other"),emptyList(),emptyList(),listOf(todo),emptyList(),"2026-11-29")
        val store=object:CareStore {
            override fun load()=CareState(ready=true,tasks=listOf(CareTask("t","산책","","")))
            override fun save(state:CareState){}
        }
        compose.setContent { DOGSTheme { PrototypeApp("todo-test",false,"",false,{},{},{},CareController(store,false),
            cloudGroup=group,onAddTodo=onAdd,onEditTodo=onEdit,onManageTodos=onManage,onToggleTask=onToggle) } }
        compose.onNodeWithTag("tab-1").performClick()
    }
    @Test fun leaderActionsAreWiredAndEditDoesNotCompleteTask() {
        var added=0;var edited="";var managed=0;var completed=0
        showTodoTab(true,{added++},{edited=it},{managed++},{completed++})
        compose.onNodeWithTag("edit-task-t").performScrollTo().performClick()
        assertEquals("t",edited);assertEquals(0,completed)
        compose.onNodeWithText("일정 관리").performScrollTo().performClick();assertEquals(1,managed)
        compose.onNodeWithTag("add-todo").performClick();assertEquals(1,added)
    }
    @Test fun memberSeesCompletionButNoScheduleMutationControls() {
        var completed=0
        showTodoTab(false,{fail("member add")},{fail("member edit")},{fail("member manage")},{completed++})
        compose.onNodeWithText("일정 관리").assertDoesNotExist()
        compose.onNodeWithTag("add-todo").assertDoesNotExist()
        compose.onNodeWithTag("edit-task-t").assertDoesNotExist()
        compose.onNodeWithTag("task-t").performScrollTo().performClick();assertEquals(1,completed)
    }

    @Test fun liveCompletionUpdatesExistingTodoUiAndSendsExplicitIntent() {
        val initial=CareState(ready=true,tasks=listOf(CareTask("t","산책","","")))
        val controller=CareController(object:CareStore {
            override fun load()=initial
            override fun save(state:CareState){}
        },false)
        val group=GroupSnapshot(User(id="me"),Group(id="g",leader_id="me"),emptyList(),emptyList(),listOf(todo),emptyList(),"2026-11-29")
        val intents=mutableListOf<Boolean>()
        compose.setContent { DOGSTheme { PrototypeApp("live-todo-test",false,"",false,{},{},{},controller,
            cloudGroup=group,onSetTaskCompleted={_,completed->intents+=completed}) } }
        compose.onNodeWithTag("tab-1").performClick()
        compose.onNodeWithTag("task-t").performScrollTo().performClick()
        assertEquals(listOf(true),intents)
        compose.runOnIdle{controller.restore(initial.copy(tasks=initial.tasks.map{it.copy(done=true)}))}
        compose.onNodeWithText("1 / 1 완료").performScrollTo().assertExists()
        compose.runOnIdle{controller.restore(initial)}
        compose.onNodeWithText("0 / 1 완료").performScrollTo().assertExists()
    }

}
