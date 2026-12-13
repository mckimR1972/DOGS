package com.teamdogs.dogs.group

import com.teamdogs.dogs.localized
import com.teamdogs.dogs.AppLanguage
import com.google.firebase.Timestamp
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

// Wording helpers for screen text. The design system writes meta lines as plain phrases instead of
// joining parts with a middle dot, and shows dates the way people say them.

/** "콩이를", "밤을". A name that does not end in a Hangul syllable keeps the neutral "을(를)". */
fun String.withObjectParticle(): String {
    val name = trim()
    if (AppLanguage.english) return name
    val last = name.lastOrNull() ?: return name
    if (last !in '가'..'힣') return "${name}을(를)"
    return name + if ((last.code - '가'.code) % 28 == 0) "를" else "을"
}

private val dayFormat get() = DateTimeFormatter.ofPattern(localized("M월 d일 (E)", "EEE, MMM d"), AppLanguage.locale)
private val dayWithYearFormat get() = DateTimeFormatter.ofPattern(localized("yyyy년 M월 d일 (E)", "EEE, MMM d, yyyy"), AppLanguage.locale)
private val dayTimeFormat get() = DateTimeFormatter.ofPattern(localized("M월 d일 HH:mm", "MMM d, HH:mm"), AppLanguage.locale)

/**
 * "오늘" or "내일" relative to [today], otherwise "12월 4일 (금)". The year is left out only when [today] shows it is
 * the same year: a date in another year, or one with nothing to compare against, reads "2027년 1월 3일 (일)", so
 * nobody accepts a request for the wrong year. Text that is not a date is returned unchanged.
 */
fun friendlyDay(day: String, today: String? = null): String {
    val date = runCatching { LocalDate.parse(day) }.getOrNull() ?: return day
    val base = today?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    return when {
        base != null && date == base -> localized("오늘", "Today")
        base != null && date == base.plusDays(1) -> localized("내일", "Tomorrow")
        base != null && date.year == base.year -> date.format(dayFormat)
        else -> date.format(dayWithYearFormat)
    }
}

/** "12월 7일 19:05" in the group's timezone. An unknown timezone falls back to Seoul, the app default. */
fun friendlyDayTime(at: Timestamp, timezone: String): String {
    val zone = runCatching { ZoneId.of(timezone) }.getOrDefault(ZoneId.of("Asia/Seoul"))
    return at.toDate().toInstant().atZone(zone).format(dayTimeFormat)
}

/**
 * A length of time as people say it: "45분", "1시간", "2시간 5분", or in English the short form that fits
 * narrow cards: "45 min", "1 hr", "2 hr 5 min". A negative value reads as 0.
 */
internal fun durationText(totalMinutes: Int, english: Boolean = AppLanguage.english): String {
    val total = totalMinutes.coerceAtLeast(0)
    val hours = total / 60
    val minutes = total % 60
    val (hourUnit, minuteUnit) = if (english) " hr" to " min" else "시간" to "분"
    return when {
        hours == 0 -> "$minutes$minuteUnit"
        minutes == 0 -> "$hours$hourUnit"
        else -> "$hours$hourUnit $minutes$minuteUnit"
    }
}

/** "매일 07:30", "월·수 반복 19:00". Without a time: "매일, 시간 미정". */
fun Todo.scheduleText(): String =
    if (due_at.isBlank()) localized("${repeat_rule.label()}, 시간 미정", "${repeat_rule.label()}, no set time") else "${repeat_rule.label()} $due_at"
