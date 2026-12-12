package com.teamdogs.dogs

import com.google.firebase.Timestamp
import com.teamdogs.dogs.group.*
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Date

class DueNoticeTextTest {
    private val todo = Todo(id = "t", title = "저녁 산책", due_at = "19:00", note = "40분")
    private val log = TodoLog(todo_id = "t", done_by = "u", occurrence_day = "2026-12-04", title = "저녁 산책")

    @Test fun notDoneShowsReminder() =
        assertEquals("돌봄 할 시간이에요\n저녁 산책\n2026년 12월 4일 (금) 19:00\n40분", dueNoticeText(todo, null, "2026-12-04", null, null))

    @Test fun doneShowsWhoAndWhen() =
        assertEquals("이미 완료됐어요\n저녁 산책\n엄마님이 19:05에 완료했어요", dueNoticeText(todo, log, "2026-12-04", "엄마", "19:05"))

    @Test fun doneButTodoDeletedUsesLoggedTitle() =
        assertEquals("이미 완료됐어요\n저녁 산책\n엄마님이 완료했어요", dueNoticeText(null, log, "2026-12-04", "엄마", null))

    @Test fun reminderForTodayOrTomorrowUsesTheRelativeWord() {
        assertEquals("돌봄 할 시간이에요\n저녁 산책\n오늘 19:00\n40분", dueNoticeText(todo, null, "2026-12-04", null, null, today = "2026-12-04"))
        assertEquals("돌봄 할 시간이에요\n저녁 산책\n12월 3일 (목) 19:00\n40분", dueNoticeText(todo, null, "2026-12-03", null, null, today = "2026-12-04"))
    }

    @Test fun deletedAndNotDone() =
        assertEquals("이미 삭제된 일정이에요.", dueNoticeText(null, null, "2026-12-04", null, null))

    @Test fun doneTimeUsesGroupTimezone() =
        // 2026-12-04 10:05 UTC is 19:05 in Seoul.
        assertEquals("19:05", doneTime(Timestamp(Date(1796378700000L)), "Asia/Seoul"))
}
