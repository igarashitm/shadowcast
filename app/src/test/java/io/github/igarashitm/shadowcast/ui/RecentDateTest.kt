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

    /** What Android's getBestDateTimePattern gives for these skeletons (CLDR). */
    private val patterns = mapOf(
        (Locale.US to RecentDate.THIS_YEAR) to "MMM d",
        (Locale.US to RecentDate.WITH_YEAR) to "MMM d, y",
        (Locale.JAPAN to RecentDate.THIS_YEAR) to "M月d日",
        (Locale.JAPAN to RecentDate.WITH_YEAR) to "y年M月d日",
        (Locale.GERMANY to RecentDate.THIS_YEAR) to "d. MMM",
        (Locale.GERMANY to RecentDate.WITH_YEAR) to "d. MMM y",
    )
    private val asked = mutableListOf<String>()

    private fun of(ms: Long, locale: Locale = Locale.US) = RecentDate.of(ms, now, zone, locale) { skeleton, l ->
        asked += skeleton
        patterns.getValue(l to skeleton)
    }

    private fun text(ms: Long, locale: Locale) = (of(ms, locale) as RecentDate.On).text

    @Test
    fun theLastWeekIsInDays() {
        assertEquals(RecentDate.Today, of(at(2026, 11, 30, 0)))
        assertEquals("later today (a clock ahead) is still today", RecentDate.Today, of(at(2026, 11, 30, 23)))
        assertEquals(RecentDate.Yesterday, of(at(2026, 11, 29, 23)))
        assertEquals(RecentDate.DaysAgo(2), of(at(2026, 11, 28)))
        assertEquals(RecentDate.DaysAgo(6), of(at(2026, 11, 24)))
        assertEquals(emptyList<String>(), asked)
    }

    @Test
    fun thisYearAsksForMonthAndDayAndOlderDatesForTheYearToo() {
        assertEquals("Nov 23", text(at(2026, 11, 23), Locale.US))
        assertEquals("Mar 4, 2024", text(at(2024, 3, 4), Locale.US))
        assertEquals("Dec 31, 2025", text(at(2025, 12, 31), Locale.US))
        assertEquals(listOf("MMMd", "yMMMd", "yMMMd"), asked)
    }

    @Test
    fun japaneseAndGermanReadAsTheirLocalesWriteThem() {
        assertEquals("11月23日", text(at(2026, 11, 23), Locale.JAPAN))
        assertEquals("2024年3月4日", text(at(2024, 3, 4), Locale.JAPAN))
        assertEquals("23. Nov.", text(at(2026, 11, 23), Locale.GERMANY))
        assertEquals("4. März 2024", text(at(2024, 3, 4), Locale.GERMANY))
    }
}
