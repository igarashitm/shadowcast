package io.github.igarashitm.shadowcast.ui

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.chrono.IsoChronology
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * How recent a show's latest episode is, for the secondary line of search results and the
 * Podcasts tab: Today, Yesterday, N days ago up to six days, then a short date, without the year
 * in the current year. The words come from string resources; the dates from [format].
 */
sealed interface RecentDate {
    data object Today : RecentDate

    data object Yesterday : RecentDate

    data class DaysAgo(val days: Int) : RecentDate

    /** [text] is the date as shown, e.g. "Mar 4" this year or "Mar 4, 2024". */
    data class On(val text: String) : RecentDate

    companion object {
        fun of(
            ms: Long,
            nowMs: Long,
            zone: ZoneId = ZoneId.systemDefault(),
            locale: Locale = Locale.getDefault(),
        ): RecentDate {
            val day = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
            val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
            val days = ChronoUnit.DAYS.between(day, today)
            return when {
                days <= 0 -> Today
                days == 1L -> Yesterday
                days <= 6 -> DaysAgo(days.toInt())
                else -> On(format(day, withYear = day.year != today.year, locale))
            }
        }

        /** [day] as the locale writes a medium date, with its year left out unless [withYear]. */
        fun format(day: LocalDate, withYear: Boolean, locale: Locale): String {
            val pattern = DateTimeFormatterBuilder.getLocalizedDateTimePattern(
                FormatStyle.MEDIUM,
                null,
                IsoChronology.INSTANCE,
                locale,
            )
            val shown = if (withYear) pattern else withoutYear(pattern)
            return day.format(DateTimeFormatter.ofPattern(shown, locale))
        }

        /** A date pattern without its year and the separator next to it: "MMM d, y" → "MMM d", "y/MM/dd" → "MM/dd". */
        fun withoutYear(pattern: String): String =
            pattern.replace(Regex("""[\s,./-]*y+[年.,/\s-]*"""), " ").trim().trim(',', '.', '/', '-').trim()
    }
}
