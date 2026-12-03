package io.github.igarashitm.shadowcast.ui

import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class PublishedDateTest {
    private val tokyo: ZoneId = ZoneOffset.ofHours(9)
    private val newYork: ZoneId = ZoneOffset.ofHours(-5)

    /** What Android's getBestDateTimePattern gives for these skeletons (CLDR, en-US). */
    private val patterns = mapOf(
        RecentDate.THIS_YEAR to "MMM d",
        RecentDate.WITH_YEAR to "MMM d, y",
        PublishedDate.HOURS_24 to "HH:mm",
        PublishedDate.HOURS_12 to "h:mm a",
    )

    private fun at(zone: ZoneId, d: Int, h: Int, m: Int = 0) =
        LocalDateTime.of(2026, 11, d, h, m).atZone(zone).toInstant().toEpochMilli()

    private fun of(ms: Long, now: Long, zone: ZoneId = tokyo, is24Hour: Boolean = true) =
        PublishedDate.of(ms, now, is24Hour, zone, Locale.US) { skeleton, _ -> patterns.getValue(skeleton) }

    @Test
    fun todayAndYesterdayHaveTheTimeOfDay() {
        val now = at(tokyo, 30, 20)
        assertEquals(PublishedDate(RecentDate.Today, "06:00"), of(at(tokyo, 30, 6), now))
        assertEquals(PublishedDate(RecentDate.Yesterday, "21:30"), of(at(tokyo, 29, 21, 30), now))
        assertEquals(PublishedDate(RecentDate.Yesterday, "9:30 PM"), of(at(tokyo, 29, 21, 30), now, is24Hour = false))
    }

    @Test
    fun olderDatesHaveNoTime() {
        val now = at(tokyo, 30, 20)
        assertEquals(PublishedDate(RecentDate.DaysAgo(3), null), of(at(tokyo, 27, 9), now))
        assertEquals(PublishedDate(RecentDate.On("Nov 20"), null), of(at(tokyo, 20, 9), now))
    }

    @Test
    fun theDayAndTimeAreTheDevicesOwn() {
        val midnightUtc = LocalDateTime.of(2026, 11, 30, 0, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        val now = at(newYork, 30, 9)
        assertEquals(PublishedDate(RecentDate.Yesterday, "19:00"), of(midnightUtc, now, newYork))
        assertEquals(PublishedDate(RecentDate.Today, "09:00"), of(midnightUtc, at(tokyo, 30, 20)))
    }
}
