package com.teamdogs.dogs

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.teamdogs.dogs.group.*
import com.teamdogs.dogs.ui.theme.DOGSTheme
import org.junit.*
import org.junit.Assert.*

class GroupManagementScreenTest {
    @get:Rule val compose = createComposeRule()
    private fun snapshot(leader: Boolean, solo: Boolean = false) = GroupSnapshot(
        User(id="me",name="나"), Group(id="g",name="우리집",leader_id=if(leader)"me" else "other"),
        listOf(GroupMember(user_id="me")) + if(solo) emptyList() else listOf(GroupMember(user_id="other",display_name="가족")),
        emptyList(),emptyList(),emptyList(),"2026-11-16")
    @Test fun soloLeaveExplainsClosureAndRequiresExplicitConfirmation() {
        var called = false
        compose.setContent { DOGSTheme { GroupManagementDialog(snapshot(true,true),GroupManagementState(),{a,_,close-> assertEquals("leave",a);assertTrue(close);called=true},{},{}) } }
        compose.onNodeWithText("그룹 탈퇴").performScrollTo().performClick()
        assertFalse(called)
        compose.onNodeWithText("그룹에서 탈퇴할까요?").assertExists()
        compose.onNodeWithText("마지막 멤버가 탈퇴하면 그룹이 종료돼요. 이후 이 그룹의 사진과 돌봄 기록을 앱에서 다시 볼 수 없어요.").assertExists()
        compose.onNodeWithText("탈퇴하기").performClick();assertTrue(called)
    }
    @Test fun leaderMustChooseFamilyBeforeTransferAndCannotLeaveFirst() {
        var target: String? = null
        compose.setContent { DOGSTheme { GroupManagementDialog(snapshot(true),GroupManagementState(),{a,t,close->assertEquals("transfer",a);assertFalse(close);target=t},{},{}) } }
        compose.onNodeWithText("그룹 탈퇴").assertIsNotEnabled()
        compose.onNodeWithText("선택한 가족에게 위임").assertIsNotEnabled()
        compose.onNodeWithText("가족").performClick()
        compose.onNodeWithText("선택한 가족에게 위임").performClick();assertNull(target)
        compose.onNodeWithText("위임하기").performClick();assertEquals("other",target)
    }
    @Test fun ordinaryMemberLeavesWithoutTransferControls() {
        var called=false
        compose.setContent { DOGSTheme { GroupManagementDialog(snapshot(false),GroupManagementState(),{a,t,close->assertEquals("leave",a);assertNull(t);assertFalse(close);called=true},{},{}) } }
        compose.onNodeWithText("선택한 가족에게 위임").assertDoesNotExist()
        compose.onNodeWithText("그룹 탈퇴").performClick()
        compose.onNodeWithText("탈퇴하기").performClick();assertTrue(called)
    }
    @Test fun cancellationDoesNotLeave() {
        var called=false
        compose.setContent { DOGSTheme { GroupManagementDialog(snapshot(false),GroupManagementState(),{_,_,_->called=true},{},{}) } }
        compose.onNodeWithText("그룹 탈퇴").performClick();compose.onNodeWithText("취소").performClick()
        assertFalse(called);compose.onNodeWithText("탈퇴하기").assertDoesNotExist()
    }
    @Test fun busyDisablesMutationAndDismiss() {
        compose.setContent { DOGSTheme { GroupManagementDialog(snapshot(true,true),GroupManagementState(busy=true),{_,_,_->},{},{}) } }
        compose.onNodeWithText("그룹 탈퇴").assertIsNotEnabled()
        compose.onNodeWithText("닫기").assertIsNotEnabled()
    }
}
