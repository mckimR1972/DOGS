package com.teamdogs.dogs

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.teamdogs.dogs.group.*
import com.teamdogs.dogs.prototype.*
import com.teamdogs.dogs.ui.theme.DOGSTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class GroupTabIntegrationTest {
    @get:Rule val compose = createComposeRule()
    private fun showGroup(leader: Boolean, invite: () -> Unit, manage: () -> Unit) {
        val group = GroupSnapshot(User(id="me",name="지민"),Group(id="test",name="우리집",leader_id=if(leader) "me" else "family"),
            listOf(GroupMember(user_id="me",role=if(leader) "leader" else "member",display_name="지민"),
                GroupMember(user_id="family",role=if(leader) "member" else "leader",display_name="민채")),
            emptyList(),emptyList(),emptyList(),"2026-11-29")
        val store = object : CareStore {
            override fun load() = CareState(ready=true,nickname="지민",groupName="우리집")
            override fun save(state: CareState) {}
        }
        val controller = CareController(store,false)
        compose.setContent { DOGSTheme { PrototypeApp("group-ui-test",false,"지민",false,{},{},{},controller,
            cloudGroup=group,onInvite=invite,onManageGroup=manage) } }
        compose.onNodeWithTag("tab-3").performClick()
    }
    @Test fun leaderCanInviteAndManageFromRedesignedGroupTab() {
        var invitations=0; var management=0
        showGroup(true,{invitations++},{management++})
        compose.onNodeWithText("민채").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("가족 초대").performScrollTo().performClick()
        compose.onNodeWithText("그룹 관리").performScrollTo().performClick()
        assertEquals(1,invitations); assertEquals(1,management)
        compose.onNodeWithText("가족 초대 안내").assertDoesNotExist()
    }
    @Test fun memberCanManageButCannotIssueInvitations() {
        var invitations=0; var management=0
        showGroup(false,{invitations++},{management++})
        compose.onNodeWithText("가족 초대").assertDoesNotExist()
        compose.onNodeWithText("가족 초대는 그룹장에게 요청해 주세요.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("그룹 관리").performScrollTo().performClick()
        assertEquals(0,invitations); assertEquals(1,management)
    }
}
