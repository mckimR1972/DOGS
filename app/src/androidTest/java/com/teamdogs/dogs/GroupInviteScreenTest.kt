package com.teamdogs.dogs

import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.teamdogs.dogs.group.*
import com.teamdogs.dogs.ui.theme.DOGSTheme
import org.junit.*
import org.junit.Assert.*

class GroupInviteScreenTest {
    @get:Rule val compose = createComposeRule()
    @Test fun entryOffersCreateOrJoinWithoutDogRegistration() {
        var selection = ""
        compose.setContent { DOGSTheme { GroupEntryScreen({selection="create"},{selection="join"},{}) } }
        compose.onNodeWithText("초대 코드로 참여하기").performClick();assertEquals("join",selection)
        compose.onNodeWithText("새 그룹 만들기").performClick();assertEquals("create",selection)
    }
    @Test fun codeMustBeCheckedBeforeExplicitJoinAndEditingClearsPreview() {
        var joined = ""
        compose.setContent { DOGSTheme {
            var ui by remember { mutableStateOf(GroupInviteState()) }
            JoinGroupScreen("민지",ui,{ui=ui.copy(preview=null,checkedCode="")},
                {ui=ui.copy(preview=InvitePreview("g","우리집"),checkedCode=it)}, {joined=it}, {}, {})
        } }
        compose.onNodeWithText("코드 확인").assertIsNotEnabled()
        compose.onNodeWithText("초대 코드 8자리").performTextInput("abcd-2345")
        compose.onNodeWithText("참여하기").assertDoesNotExist()
        compose.onNodeWithText("코드 확인").performClick()
        compose.onNodeWithText("‘우리집’ 그룹에 참여하시겠어요?").assertExists()
        compose.onNodeWithText("참여하기").performScrollTo().performClick();assertEquals("민지",joined)
        compose.onNodeWithText("초대 코드 8자리").performTextReplacement("BCDE3456")
        compose.onNodeWithText("참여하기").assertDoesNotExist()
    }
    @Test fun joinRequiresNameAndBusyBlocksRepeatTaps() {
        compose.setContent { DOGSTheme { JoinGroupScreen("",GroupInviteState(busy=true),{}, {}, {}, {}, {}) } }
        compose.onNodeWithText("코드 확인").assertIsNotEnabled()
        compose.onNodeWithText("가족에게 표시할 이름").assertIsNotEnabled()
        compose.onNodeWithContentDescription("뒤로").assertIsNotEnabled()
    }
    @Test fun revokeRequiresConfirmationAndShowsExistingMemberPolicy() {
        var action=""
        compose.setContent { DOGSTheme { GroupInviteDialog(GroupInviteState(invite=GroupInvite("ABCD2345",Long.MAX_VALUE)),{action=it},{}) } }
        compose.onNodeWithText("초대 코드 취소").performScrollTo().performClick()
        compose.onNodeWithText("기존 코드는 사용할 수 없게 돼요. 이미 가입한 가족은 유지돼요.").assertExists()
        assertEquals("",action)
        compose.onNodeWithText("확인").performClick();assertEquals("revoke",action)
    }
    @Test fun expiredCodeCannotBeCopiedOrShared() {
        compose.setContent { DOGSTheme { GroupInviteDialog(GroupInviteState(invite=GroupInvite("ABCD2345",1)),{},{}) } }
        compose.onNodeWithText("코드 복사").assertDoesNotExist()
        compose.onNodeWithText("공유").assertDoesNotExist()
        compose.onNodeWithText("초대 코드 발급").assertExists()
    }
}
