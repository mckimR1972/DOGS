package com.teamdogs.dogs

import com.teamdogs.dogs.tips.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class HealthTipsTest {
    @Test fun sameDayGivesSameTip() {
        val day = LocalDate.of(2026, 12, 8)
        assertEquals(tipOfTheDay(day), tipOfTheDay(day))
    }

    @Test fun nextDayGivesDifferentTip() {
        val day = LocalDate.of(2026, 12, 8)
        assertNotEquals(tipOfTheDay(day), tipOfTheDay(day.plusDays(1)))
    }

    @Test fun offsetPagesWithoutRepeatingImmediately() {
        val day = LocalDate.of(2026, 12, 8)
        assertNotEquals(tipOfTheDay(day, 0), tipOfTheDay(day, 1))
    }

    @Test fun winterNeverShowsSummerTips() {
        var day = LocalDate.of(2026, 12, 1)
        repeat(90) {
            val tip = tipOfTheDay(day)
            assertTrue(tip.season == null || tip.season == Season.WINTER)
            day = day.plusDays(1)
        }
    }

    @Test fun everySeasonHasItsOwnTips() {
        for (month in listOf(4, 7, 10, 1)) {
            val date = LocalDate.of(2026, month, 15)
            assertTrue(tipsFor(date).any { it.season == Season.of(date) })
        }
    }

    @Test fun tipsAreShortAndSourced() {
        for (tip in HealthTips) {
            assertTrue(tip.text, tip.text.length <= 45)
            assertTrue(tip.text, tip.source.isNotBlank())
        }
        assertEquals(HealthTips.size, HealthTips.map { it.text }.toSet().size)
    }

    @Test fun seasonBoundaries() {
        assertEquals(Season.WINTER, Season.of(LocalDate.of(2026, 2, 28)))
        assertEquals(Season.SPRING, Season.of(LocalDate.of(2026, 3, 1)))
        assertEquals(Season.WINTER, Season.of(LocalDate.of(2026, 12, 1)))
    }
}
