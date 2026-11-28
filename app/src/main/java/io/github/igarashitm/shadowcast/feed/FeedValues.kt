package io.github.igarashitm.shadowcast.feed

import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoField
import java.util.Locale

/**
 * Lenient parsing of the date and duration formats found in real feeds. RSS asks for RFC 822 dates
 * and `itunes:duration` in seconds or `[[HH:]MM:]SS`, but feeds use many variants, so anything
 * unparseable becomes `null` instead of failing the whole feed.
 */
object FeedValues {
    private val zoneAbbreviations = mapOf(
        "UT" to "+0000",
        "UTC" to "+0000",
        "GMT" to "+0000",
        "Z" to "+0000",
        "EST" to "-0500",
        "EDT" to "-0400",
        "CST" to "-0600",
        "CDT" to "-0500",
        "MST" to "-0700",
        "MDT" to "-0600",
        "PST" to "-0800",
        "PDT" to "-0700",
    )

    private val rfc822: DateTimeFormatter = DateTimeFormatterBuilder()
        .parseCaseInsensitive()
        .appendPattern("d MMM ")
        .appendValueReduced(ChronoField.YEAR, 2, 4, 1950)
        .appendPattern(" H:mm")
        .optionalStart().appendPattern(":ss").optionalEnd()
        .appendPattern(" xx")
        .toFormatter(Locale.ENGLISH)

    /** Parses an RSS/Atom date to epoch milliseconds. */
    fun parseDate(raw: String?): Long? {
        val text = raw?.trim()?.replace(Regex("\\s+"), " ")?.ifEmpty { null } ?: return null
        return parseRfc822(text) ?: parseIso(text)
    }

    /** The weekday is dropped: feeds often get it wrong, and the date alone is unambiguous. */
    private fun parseRfc822(raw: String): Long? {
        val text = raw.replace(Regex("^[A-Za-z]+,\\s*"), "")
        val zone = text.substringAfterLast(' ')
        val normalized = zoneAbbreviations[zone.uppercase()]?.let { text.dropLast(zone.length) + it }
            ?: if (zone.matches(
                    Regex("[+-]\\d{2}:\\d{2}"),
                )
            ) {
                text.dropLast(zone.length) + zone.replace(":", "")
            } else {
                text
            }
        return try {
            ZonedDateTime.parse(normalized, rfc822).toInstant().toEpochMilli()
        } catch (_: DateTimeParseException) {
            null
        }
    }

    private fun parseIso(text: String): Long? = try {
        OffsetDateTime.parse(text).toInstant().toEpochMilli()
    } catch (_: DateTimeParseException) {
        try {
            LocalDateTime.parse(text).toInstant(ZoneOffset.UTC).toEpochMilli()
        } catch (_: DateTimeParseException) {
            null
        }
    }

    /** Parses `itunes:duration` (seconds, `MM:SS` or `HH:MM:SS`, possibly fractional) to milliseconds. */
    fun parseDuration(raw: String?): Long? {
        val text = raw?.trim()?.ifEmpty { null } ?: return null
        val parts = text.split(':')
        if (parts.size > 3) return null
        val numbers = parts.map { it.trim().toDoubleOrNull() ?: return null }
        if (numbers.any { it < 0 }) return null
        val seconds = numbers.fold(0.0) { total, n -> total * 60 + n }
        return (seconds * 1000).toLong().takeIf { it > 0 }
    }
}
