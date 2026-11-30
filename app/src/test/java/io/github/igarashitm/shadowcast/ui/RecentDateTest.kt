package io.github.igarashitm.shadowcast.ui

import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class RecentDateTest {
    private val zone: ZoneId = ZoneOffset.ofHours(9)
    private fun at(y: Int, m: Int, d: Int, h: Int = 12) =
        LocalDateTime.of(y, m, d, h, 0).atZone(zone).toInstant().toEpochMilli()
    private val now = at(2026, 11, 30, 8)

    private fun of(ms: Long, locale: Locale = Locale.US) = RecentDate.of(ms, now, zone, locale)

    @Test
    fun theLastWeekIsInDays() {
        assertEquals(RecentDate.Today, of(at(2026, 11, 30, 0)))
        assertEquals("later today (a clock ahead) is still today", RecentDate.Today, of(at(2026, 11, 30, 23)))
        assertEquals(RecentDate.Yesterday, of(at(2026, 11, 29, 23)))
        assertEquals(RecentDate.DaysAgo(2), of(at(2026, 11, 28)))
        assertEquals(RecentDate.DaysAgo(6), of(at(2026, 11, 24)))
    }

    @Test
    fun olderDatesLeaveOutTheYearOnlyThisYear() {
        assertEquals(RecentDate.On("Nov 23"), of(at(2026, 11, 23)))
        assertEquals(RecentDate.On("Mar 4, 2024"), of(at(2024, 3, 4)))
        assertEquals(RecentDate.On("Dec 31, 2025"), of(at(2025, 12, 31)))
    }

    @Test
    fun otherLocalesKeepTheirOrder() {
        val japanese = (of(at(2026, 3, 4), Locale.JAPAN) as RecentDate.On).text
        assertEquals("03/04", japanese)
        assertEquals("2024/03/04", (of(at(2024, 3, 4), Locale.JAPAN) as RecentDate.On).text)
        assertEquals("04.03", (of(at(2026, 3, 4), Locale.GERMANY) as RecentDate.On).text)
    }

    @Test
    fun theYearAndItsSeparatorComeOut() {
        assertEquals("MMM d", RecentDate.withoutYear("MMM d, y"))
        assertEquals("MM/dd", RecentDate.withoutYear("y/MM/dd"))
        assertEquals("dd.MM", RecentDate.withoutYear("dd.MM.y"))
        assertEquals("d MMM", RecentDate.withoutYear("d MMM y"))
        assertEquals("M月d日", RecentDate.withoutYear("y年M月d日"))
    }
}
