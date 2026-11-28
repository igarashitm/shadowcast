package io.github.igarashitm.shadowcast.feed

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FeedValuesTest {
    private fun millis(iso: String) = Instant.parse(iso).toEpochMilli()

    @Test
    fun parsesRfc822Variants() {
        val expected = millis("2026-11-25T06:00:00Z")
        assertEquals(expected, FeedValues.parseDate("Wed, 25 Nov 2026 06:00:00 +0000"))
        assertEquals(expected, FeedValues.parseDate("Wed, 25 Nov 2026 06:00:00 GMT"))
        assertEquals(expected, FeedValues.parseDate("25 Nov 2026 06:00 UT"))
        assertEquals(expected, FeedValues.parseDate("  wed,  25 nov 2026 01:00:00 est "))
        assertEquals(expected, FeedValues.parseDate("Wed, 25 Nov 2026 15:00:00 +09:00"))
        assertEquals(expected, FeedValues.parseDate("Wed, 25 Nov 26 06:00:00 +0000"))
        assertEquals(expected, FeedValues.parseDate("Tue, 25 Nov 2026 06:00:00 +0000"))
    }

    @Test
    fun parsesIsoDates() {
        assertEquals(millis("2026-11-25T06:00:00Z"), FeedValues.parseDate("2026-11-25T06:00:00Z"))
        assertEquals(millis("2026-11-25T06:00:00Z"), FeedValues.parseDate("2026-11-25T15:00:00+09:00"))
        assertEquals(millis("2026-11-25T06:00:00Z"), FeedValues.parseDate("2026-11-25T06:00:00"))
    }

    @Test
    fun rejectsUnparseableDates() {
        assertNull(FeedValues.parseDate(null))
        assertNull(FeedValues.parseDate(" "))
        assertNull(FeedValues.parseDate("yesterday"))
        assertNull(FeedValues.parseDate("Wed, 25 Nov 2026 06:00:00 XYZ"))
    }

    @Test
    fun parsesDurations() {
        assertEquals(3_723_000L, FeedValues.parseDuration("1:02:03"))
        assertEquals(2_730_000L, FeedValues.parseDuration("45:30"))
        assertEquals(2_730_000L, FeedValues.parseDuration("2730"))
        assertEquals(1_500L, FeedValues.parseDuration("1.5"))
        assertEquals(90_000L, FeedValues.parseDuration(" 00:01:30 "))
    }

    @Test
    fun rejectsBadDurations() {
        assertNull(FeedValues.parseDuration(null))
        assertNull(FeedValues.parseDuration(""))
        assertNull(FeedValues.parseDuration("bogus"))
        assertNull(FeedValues.parseDuration("1:2:3:4"))
        assertNull(FeedValues.parseDuration("-5"))
        assertNull(FeedValues.parseDuration("0"))
    }
}
