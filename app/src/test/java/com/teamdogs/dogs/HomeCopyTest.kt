package com.teamdogs.dogs

import com.teamdogs.dogs.prototype.*
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeCopyTest {
    @Test fun headlineCountsTasksAndNamesTheDogOnlyWhenItsListIsEmpty() {
        assertEquals("오늘 돌봄 3개 중\n1개를 마쳤어요", homeHeadline(3, 1, null))
        assertEquals("오늘 돌봄 3개 중\n1개를 마쳤어요", homeHeadline(3, 1, "콩이"))
        assertEquals("오늘은 예정된 돌봄이 없어요", homeHeadline(0, 0, null))
        assertEquals("콩이의 오늘 돌봄이 없어요", homeHeadline(0, 0, "콩이"))
    }

    @Test fun idleCardForTheWholeGroupDependsOnWhatExistsAndWhoMayAdd() {
        assertEquals("오늘의 돌봄을 모두 마쳤어요", homeIdleCard(3, null, groupHasTodos = true, canCreate = false).first)
        assertEquals("오늘은 쉬어 가요", homeIdleCard(0, null, groupHasTodos = true, canCreate = true).first)
        assertEquals("첫 돌봄을 추가해 볼까요?", homeIdleCard(0, null, groupHasTodos = false, canCreate = true).first)
        assertEquals("할 일은 그룹장이 만들어요", homeIdleCard(0, null, groupHasTodos = false, canCreate = false).first)
    }

    @Test fun idleCardForOneDogNeverSoundsLikeTheWholeDay() {
        assertEquals("콩이의 오늘 돌봄을 모두 마쳤어요", homeIdleCard(2, "콩이", groupHasTodos = true, canCreate = true).first)
        // Even a member of a group without any to-do is pointed at "전체" first, not told the group is empty.
        assertEquals("전체 보기에서 확인해 보세요", homeIdleCard(0, "콩이", groupHasTodos = false, canCreate = false).first)
    }

    @Test fun nothingLeftLineSaysWhetherOneTaskIsStillWaiting() {
        assertEquals("지금 할 일 하나만 남았어요.", homeNothingLeft(true, null))
        assertEquals("남은 일이 없어요.", homeNothingLeft(false, null))
        assertEquals("콩이의 일은 지금 할 일 하나만 남았어요.", homeNothingLeft(true, "콩이"))
        assertEquals("콩이의 남은 일이 없어요.", homeNothingLeft(false, "콩이"))
    }
}
