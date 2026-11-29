package io.github.igarashitm.shadowcast.ui

import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * Dates, numbers and sizes in the device's locale (#64). Formatters are made per call with
 * [Locale.getDefault], so a language change applies without restarting. Playback times stay
 * h:mm:ss ([clock]), which reads the same in every language the app supports.
 */
object Formats {
    fun date(ms: Long, locale: Locale = Locale.getDefault()): String =
        Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale))

    fun dateTime(ms: Long, locale: Locale = Locale.getDefault()): String =
        Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(locale))

    fun number(value: Long, locale: Locale = Locale.getDefault()): String =
        NumberFormat.getIntegerInstance(locale).format(value)

    /** Megabytes (10⁶ bytes, as download sizes are given) with [decimals] digits after the point. */
    fun megabytes(bytes: Long, decimals: Int = 0, locale: Locale = Locale.getDefault()): String =
        NumberFormat.getNumberInstance(locale).apply {
            minimumFractionDigits = decimals
            maximumFractionDigits = decimals
        }.format(bytes / 1_000_000.0)

    fun clock(ms: Long): String {
        val totalSeconds = ms / 1000
        val h = totalSeconds / 3600
        val m = (totalSeconds % 3600) / 60
        val s = totalSeconds % 60
        return if (h >
            0
        ) {
            String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.ROOT, "%d:%02d", m, s)
        }
    }
}
