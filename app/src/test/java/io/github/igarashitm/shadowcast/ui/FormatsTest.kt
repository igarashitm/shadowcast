package io.github.igarashitm.shadowcast.ui

import java.util.Locale
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Test

class FormatsTest {
    @Test
    fun numbersAndSizesFollowTheLocale() {
        assertEquals("1,234,567", Formats.number(1_234_567, Locale.US))
        assertEquals("1.234.567", Formats.number(1_234_567, Locale.GERMANY))
        assertEquals("58.6", Formats.megabytes(58_572_536, 1, Locale.US))
        assertEquals("58,6", Formats.megabytes(58_572_536, 1, Locale.GERMANY))
        assertEquals("59", Formats.megabytes(58_572_536, locale = Locale.JAPAN))
    }

    @Test
    fun datesFollowTheLocale() {
        val zone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        try {
            val ms = 1_795_000_000_000L
            assertEquals("2026/11/18", Formats.date(ms, Locale.JAPAN))
            assertEquals("Nov 18, 2026", Formats.date(ms, Locale.US))
        } finally {
            TimeZone.setDefault(zone)
        }
    }

    @Test
    fun playbackTimesAreClocks() {
        assertEquals("0:05", Formats.clock(5_400))
        assertEquals("12:03", Formats.clock(723_000))
        assertEquals("1:02:03", Formats.clock(3_723_000))
    }
}
