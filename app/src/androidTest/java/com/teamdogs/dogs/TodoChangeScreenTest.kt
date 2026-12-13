package com.teamdogs.dogs

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.teamdogs.dogs.group.*
import com.teamdogs.dogs.prototype.*
import com.teamdogs.dogs.ui.theme.DOGSTheme
import org.junit.*
import org.junit.Assert.*

class TodoChangeScreenTest {
    @get:Rule val compose=createComposeRule()
    private val todo=Todo("t","g",null,"아침 급여",RepeatRule(),"08:00","leader")
    private val request=ChangeRequest(id="r",todo_id="t",proposer_id="member",base=todo.changeFields(),
        payload=todo.copy(title="저녁 급여",due_at="19:00",repeat_rule=RepeatRule("weekly",listOf(1,3))).changeFields(),reason="저녁에 돌볼게요")
    private fun group(leader:Boolean)=GroupSnapshot(User(id=if(leader)"leader" else "member"),Group(id="g",leader_id="leader"),
        listOf(GroupMember(user_id="member",display_name="가족")),emptyList(),listOf(todo),emptyList(),"2026-11-29",changes=listOf(request))
    @Test fun proposalEditorReusesFieldsWithoutDeleteAndLabelsApprovalRequirement(){
        var saved:Todo?=null
        compose.setContent{DOGSTheme{TodoEditorDialog(todo,false,emptyList(),TodoEditorState(),{},{saved=it},{fail("delete")},proposal=true)}}
        compose.onNodeWithText("할 일 변경 제안").assertExists();compose.onNodeWithText("일정 삭제").assertDoesNotExist()
        compose.onNodeWithTag("todo-title").performTextReplacement("저녁 급여")
        compose.onNodeWithText("제안 보내기").performClick();assertEquals("저녁 급여",saved!!.title)
    }
    @Test fun leaderReviewsBeforeAfterAndMustConfirmApproval(){
        var decisions=0
        compose.setContent{DOGSTheme{TodoChangeDetail(group(true),request,TodoChangeState(),{assertTrue(it);decisions++},{})}}
        compose.onNodeWithText("변경 전").assertExists();compose.onNodeWithText("제안 내용").performScrollTo().assertExists()
        compose.onNodeWithText("승인").performClick();assertEquals(0,decisions)
        compose.onNodeWithText("이 제안을 승인할까요?").assertExists()
        compose.onNodeWithTag("confirm-change").performClick();assertEquals(1,decisions)
    }
    @Test fun rejectionCanBeCancelledBeforeSending(){
        var decisions=0
        compose.setContent{DOGSTheme{TodoChangeDetail(group(true),request,TodoChangeState(),{decisions++},{})}}
        compose.onNodeWithText("거절").performClick();compose.onNodeWithText("취소").performClick();assertEquals(0,decisions)
        compose.onNodeWithText("거절").performClick();compose.onNodeWithTag("confirm-change").performClick();assertEquals(1,decisions)
    }
    @Test fun memberHasReadOnlyDetailAndSeesOnlyOwnInbox(){
        val others=request.copy(id="other",proposer_id="someone",base=todo.copy(title="다른 가족 제안").changeFields())
        compose.setContent{DOGSTheme{TodoChangeInbox(group(false).copy(changes=listOf(request,others)),TodoChangeState(),{},{})}}
        compose.onNodeWithText("내 변경 제안").assertExists();compose.onNodeWithText("다른 가족 제안").assertDoesNotExist()
        compose.onNodeWithTag("change-r").assertExists()
    }
    @Test fun memberCannotApproveOrRejectDetail(){
        compose.setContent{DOGSTheme{TodoChangeDetail(group(false),request,TodoChangeState(),{fail("member decision")},{})}}
        compose.onNodeWithText("승인").assertDoesNotExist();compose.onNodeWithText("거절").assertDoesNotExist()
    }
    @Test fun conflictExplainsWhyAndCannotBeApprovedAgain(){
        compose.setContent{DOGSTheme{TodoChangeDetail(group(true),request.copy(status="conflict",resolution="일정이 변경되어 적용하지 않았어요."),TodoChangeState(),{fail("terminal decision")},{})}}
        compose.onNodeWithTag("change-status").assertTextEquals("적용 불가")
        compose.onNodeWithText("일정이 변경되어 적용하지 않았어요.").performScrollTo().assertExists()
        compose.onNodeWithText("승인").assertDoesNotExist()
    }
    @Test fun disconnectedOrSavingStateDisablesDecisions(){
        compose.setContent{DOGSTheme{TodoChangeDetail(group(true),request,TodoChangeState(),{fail("offline decision")},{},canRespond=false)}}
        compose.onNodeWithText("승인").assertIsNotEnabled();compose.onNodeWithText("거절").assertIsNotEnabled()
        compose.onNodeWithText("닫기").assertIsEnabled()
    }
    @Test fun memberTodoTabWiresProposalAndInboxWithoutDirectEdit(){
        var proposed=0;var inbox=0
        val controller=CareController(object:CareStore{
            override fun load()=CareState(ready=true,tasks=listOf(CareTask("t","아침 급여","08:00","")))
            override fun save(state:CareState){}
        },false)
        compose.setContent{DOGSTheme{PrototypeApp("change-test",false,"",false,{},{},{},controller,
            cloudGroup=group(false),onProposeTodo={proposed++},onReviewChanges={inbox++},pendingChangeCount=1)}}
        compose.onNodeWithTag("tab-1").performClick()
        compose.onNodeWithTag("todo-propose").performScrollTo().performClick();assertEquals(1,proposed)
        compose.onNodeWithTag("todo-changes").performScrollTo().performClick();assertEquals(1,inbox)
        compose.onNodeWithText("내 제안 (1)").assertExists();compose.onNodeWithTag("edit-task-t").assertDoesNotExist()
    }
}
