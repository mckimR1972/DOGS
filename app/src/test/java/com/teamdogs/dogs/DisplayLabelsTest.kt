package com.teamdogs.dogs

import com.teamdogs.dogs.group.CareRequest
import com.teamdogs.dogs.group.ChangeRequest
import com.teamdogs.dogs.group.FormerGroupMember
import com.teamdogs.dogs.group.Group
import com.teamdogs.dogs.group.GroupMember
import com.teamdogs.dogs.group.GroupSnapshot
import com.teamdogs.dogs.group.RepeatRule
import com.teamdogs.dogs.group.User
import com.teamdogs.dogs.group.label
import com.teamdogs.dogs.group.memberName
import com.teamdogs.dogs.group.statusLabel
import com.teamdogs.dogs.prototype.CareTask
import com.teamdogs.dogs.prototype.Pet
import com.teamdogs.dogs.prototype.localizedDemo
import com.teamdogs.dogs.prototype.sampleCareState
import org.junit.Assert.assertEquals
import org.junit.Test

/** Short labels and names shown on cards and lists (unit tests run with the default Korean setting). */
class DisplayLabelsTest {
    @Test fun careRequestStatusLabels() {
        assertEquals("응답 대기", CareRequest(status = "pending").statusLabel())
        assertEquals("수락됨", CareRequest(status = "accepted").statusLabel())
        assertEquals("거절됨", CareRequest(status = "rejected").statusLabel())
        assertEquals("처리 불가", CareRequest(status = "unavailable").statusLabel())
        assertEquals("처리 불가", CareRequest(status = "something-new").statusLabel())
    }

    @Test fun changeRequestStatusLabels() {
        assertEquals("검토 대기", ChangeRequest(status = "pending").statusLabel())
        assertEquals("승인됨", ChangeRequest(status = "approved").statusLabel())
        assertEquals("거절됨", ChangeRequest(status = "rejected").statusLabel())
        assertEquals("적용 불가", ChangeRequest(status = "conflict").statusLabel())
    }

    @Test fun repeatRuleLabelListsDaysInWeekOrder() {
        assertEquals("매일", RepeatRule("daily").label())
        assertEquals("월·수·금 반복", RepeatRule("weekly", listOf(5, 1, 3)).label())
        assertEquals("일 반복", RepeatRule("weekly", listOf(7)).label())
        assertEquals("월·화·수·목·금·토·일 반복", RepeatRule("weekly", (7 downTo 1).toList()).label())
    }

    @Test fun repeatRuleLabelSkipsDayNumbersOutsideTheWeek() {
        assertEquals("월 반복", RepeatRule("weekly", listOf(0, 1, 8)).label())
    }

    private val me = User(id = "me", name = "민지")
    private fun snapshot(members: List<GroupMember> = emptyList(), former: List<FormerGroupMember> = emptyList()) =
        GroupSnapshot(me, Group(id = "g"), members, emptyList(), emptyList(), emptyList(), "2026-12-13", former)

    @Test fun memberNameUsesMyProfileForMe() {
        val s = snapshot(listOf(GroupMember(user_id = "me", display_name = "예전 이름")))
        assertEquals("민지", s.memberName("me"))
    }

    @Test fun memberNameUsesTheNameTheGroupSees() {
        val s = snapshot(listOf(GroupMember(user_id = "dad", display_name = "아빠")))
        assertEquals("아빠", s.memberName("dad"))
    }

    @Test fun memberNameKeepsFormerMembersRecognisable() {
        val s = snapshot(listOf(GroupMember(user_id = "dad", display_name = " ")),
            listOf(FormerGroupMember(user_id = "dad", display_name = "아빠"), FormerGroupMember(user_id = "mom", display_name = "엄마")))
        assertEquals("아빠", s.memberName("dad"))
        assertEquals("엄마", s.memberName("mom"))
    }

    @Test fun memberNameFallsBackWhenNobodyIsKnown() {
        val s = snapshot(former = listOf(FormerGroupMember(user_id = "ghost", display_name = "")))
        assertEquals("가족 구성원", s.memberName("ghost"))
        assertEquals("가족 구성원", s.memberName("stranger"))
    }

    @Test fun demoSampleNamesFollowTheCurrentLanguage() {
        val english = sampleCareState().copy(groupName = "Our family", nickname = "Minji",
            pets = listOf(Pet("kong", "Kongi"), Pet("bori", "Bori")),
            tasks = sampleCareState().tasks.map { it.copy(title = "x", note = "y") },
            requestAnswer = "Demo request accepted.")
        val shown = english.localizedDemo()
        assertEquals("우리집", shown.groupName)
        assertEquals("민지", shown.nickname)
        assertEquals(listOf("콩이", "보리"), shown.pets.map { it.name })
        assertEquals(sampleCareState().tasks.map { it.title }, shown.tasks.map { it.title })
        assertEquals("샘플 요청을 수락했어요.", shown.requestAnswer)
    }

    @Test fun demoKeepsWhatThePersonChanged() {
        val custom = sampleCareState().copy(groupName = "행복한 집", nickname = "지수",
            pets = listOf(Pet("kong", "초코"), Pet("new", "Kongi")),
            tasks = sampleCareState().tasks + CareTask("mine", "약 먹이기", "21:00", "kong", "반 알", done = true),
            requestAnswer = "직접 적은 답장")
        val shown = custom.localizedDemo()
        assertEquals("행복한 집", shown.groupName)
        assertEquals("지수", shown.nickname)
        assertEquals(listOf("초코", "Kongi"), shown.pets.map { it.name })
        assertEquals(CareTask("mine", "약 먹이기", "21:00", "kong", "반 알", done = true), shown.tasks.last())
        assertEquals(custom.tasks.map { it.done }, shown.tasks.map { it.done })
        assertEquals("직접 적은 답장", shown.requestAnswer)
    }
}
