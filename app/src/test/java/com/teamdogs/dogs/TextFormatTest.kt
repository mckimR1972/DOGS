package com.teamdogs.dogs

import com.google.firebase.Timestamp
import com.teamdogs.dogs.group.*
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Date

class TextFormatTest {
    @Test fun objectParticleFollowsFinalConsonant() {
        assertEquals("콩이를", "콩이".withObjectParticle())
        assertEquals("초코를", "초코".withObjectParticle())
        assertEquals("밤을", "밤".withObjectParticle())
        assertEquals("별을", " 별 ".withObjectParticle())
    }

    @Test fun objectParticleStaysNeutralForNonHangulNames() {
        assertEquals("Max을(를)", "Max".withObjectParticle())
        assertEquals("콩이2을(를)", "콩이2".withObjectParticle())
        assertEquals("", "".withObjectParticle())
    }

    @Test fun friendlyDayUsesRelativeWordsNearToday() {
        assertEquals("오늘", friendlyDay("2026-12-04", "2026-12-04"))
        assertEquals("내일", friendlyDay("2026-12-05", "2026-12-04"))
        assertEquals("12월 3일 (목)", friendlyDay("2026-12-03", "2026-12-04"))
    }

    @Test fun friendlyDayShowsTheYearUnlessTodayProvesItIsTheSame() {
        assertEquals("2027년 1월 3일 (일)", friendlyDay("2027-01-03", "2026-12-30"))
        assertEquals("2025년 12월 31일 (수)", friendlyDay("2025-12-31", "2026-01-02"))
        assertEquals("내일", friendlyDay("2027-01-01", "2026-12-31"))
        assertEquals("2026년 12월 4일 (금)", friendlyDay("2026-12-04"))
    }

    @Test fun friendlyDayKeepsTextThatIsNotADate() {
        assertEquals("", friendlyDay(""))
        assertEquals("곧", friendlyDay("곧", "2026-12-04"))
        assertEquals("2026년 12월 4일 (금)", friendlyDay("2026-12-04", "잘못된 날짜"))
    }

    @Test fun friendlyDayTimeUsesGroupTimezoneAndSurvivesBadZone() {
        // 2026-12-04 10:05 UTC is 19:05 in Seoul.
        val at = Timestamp(Date(1796378700000L))
        assertEquals("12월 4일 19:05", friendlyDayTime(at, "Asia/Seoul"))
        assertEquals("12월 4일 10:05", friendlyDayTime(at, "UTC"))
        assertEquals("12월 4일 19:05", friendlyDayTime(at, "없는/시간대"))
    }

    @Test fun durationTextSwitchesToHoursFromSixtyMinutes() {
        assertEquals("1분", durationText(1, english = false))
        assertEquals("59분", durationText(59, english = false))
        assertEquals("1시간", durationText(60, english = false))
        assertEquals("1시간 1분", durationText(61, english = false))
        assertEquals("2시간 5분", durationText(125, english = false))
        assertEquals("0분", durationText(-3, english = false))
    }

    @Test fun durationTextUsesShortUnitsInEnglish() {
        assertEquals("1 min", durationText(1, english = true))
        assertEquals("45 min", durationText(45, english = true))
        assertEquals("1 hr", durationText(60, english = true))
        assertEquals("1 hr 1 min", durationText(61, english = true))
        assertEquals("2 hr", durationText(120, english = true))
        assertEquals("2 hr 43 min", durationText(163, english = true))
    }

    @Test fun scheduleTextReadsAsAPhrase() {
        assertEquals("매일 07:30", Todo(due_at = "07:30").scheduleText())
        assertEquals("월·수 반복 19:00", Todo(due_at = "19:00", repeat_rule = RepeatRule("weekly", listOf(3, 1))).scheduleText())
        assertEquals("매일, 시간 미정", Todo().scheduleText())
    }
}
