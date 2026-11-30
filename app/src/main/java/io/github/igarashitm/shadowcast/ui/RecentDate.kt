package io.github.igarashitm.shadowcast.ui

import android.text.format.DateFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * How recent a show's latest episode is, for the secondary line of search results and the
 * Podcasts tab: Today, Yesterday, N days ago up to six days, then a short date, without the year
 * in the current year. The words come from string resources; the dates from the locale's pattern
 * for a month-and-day skeleton ([THIS_YEAR], [WITH_YEAR]).
 */
sealed interface RecentDate {
    data object Today : RecentDate

    data object Yesterday : RecentDate

    data class DaysAgo(val days: Int) : RecentDate

    /** [text] is the date as shown, e.g. "Mar 4" this year or "Mar 4, 2024". */
    data class On(val text: String) : RecentDate

    companion object {
        /** The skeletons asked of the locale: month and day this year, with the year before. */
        const val THIS_YEAR = "MMMd"
        const val WITH_YEAR = "yMMMd"

        /**
         * [ms] relative to [nowMs]. [pattern] turns a skeleton into the locale's date pattern
         * (Android's best pattern on a device, so Japanese reads 11月23日), which keeps this testable.
         */
        fun of(
            ms: Long,
            nowMs: Long,
            zone: ZoneId = ZoneId.systemDefault(),
            locale: Locale = Locale.getDefault(),
            pattern: (skeleton: String, Locale) -> String = ::bestPattern,
        ): RecentDate {
            val day = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
            val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
            val days = ChronoUnit.DAYS.between(day, today)
            return when {
                days <= 0 -> Today

                days == 1L -> Yesterday

                days <= 6 -> DaysAgo(days.toInt())

                else -> {
                    val skeleton = if (day.year == today.year) THIS_YEAR else WITH_YEAR
                    On(day.format(DateTimeFormatter.ofPattern(pattern(skeleton, locale), locale)))
                }
            }
        }

        private fun bestPattern(skeleton: String, locale: Locale): String =
            DateFormat.getBestDateTimePattern(locale, skeleton)
    }
}
