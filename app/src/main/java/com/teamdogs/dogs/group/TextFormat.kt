package com.teamdogs.dogs.group

import com.google.firebase.Timestamp
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

// Wording helpers for screen text. The design system writes meta lines as plain phrases instead of
// joining parts with a middle dot, and shows dates the way people say them.

/** "콩이를", "밤을". A name that does not end in a Hangul syllable keeps the neutral "을(를)". */
fun String.withObjectParticle(): String {
    val name = trim()
    val last = name.lastOrNull() ?: return name
    if (last !in '가'..'힣') return "${name}을(를)"
    return name + if ((last.code - '가'.code) % 28 == 0) "를" else "을"
}

private val dayFormat = DateTimeFormatter.ofPattern("M월 d일 (E)", Locale.KOREAN)
private val dayWithYearFormat = DateTimeFormatter.ofPattern("yyyy년 M월 d일 (E)", Locale.KOREAN)
private val dayTimeFormat = DateTimeFormatter.ofPattern("M월 d일 HH:mm", Locale.KOREAN)

/**
 * "오늘" or "내일" relative to [today], otherwise "12월 4일 (금)". The year is left out only when [today] shows it is
 * the same year: a date in another year, or one with nothing to compare against, reads "2027년 1월 3일 (일)", so
 * nobody accepts a request for the wrong year. Text that is not a date is returned unchanged.
 */
fun friendlyDay(day: String, today: String? = null): String {
    val date = runCatching { LocalDate.parse(day) }.getOrNull() ?: return day
    val base = today?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    return when {
        base != null && date == base -> "오늘"
        base != null && date == base.plusDays(1) -> "내일"
        base != null && date.year == base.year -> date.format(dayFormat)
        else -> date.format(dayWithYearFormat)
    }
}

/** "12월 7일 19:05" in the group's timezone. An unknown timezone falls back to Seoul, the app default. */
fun friendlyDayTime(at: Timestamp, timezone: String): String {
    val zone = runCatching { ZoneId.of(timezone) }.getOrDefault(ZoneId.of("Asia/Seoul"))
    return at.toDate().toInstant().atZone(zone).format(dayTimeFormat)
}

/** "매일 07:30", "월·수 반복 19:00". Without a time: "매일, 시간 미정". */
fun Todo.scheduleText(): String =
    if (due_at.isBlank()) "${repeat_rule.label()}, 시간 미정" else "${repeat_rule.label()} $due_at"
