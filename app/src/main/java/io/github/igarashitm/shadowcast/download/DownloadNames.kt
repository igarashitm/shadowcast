package io.github.igarashitm.shadowcast.download

import java.time.Instant
import java.time.ZoneOffset

/**
 * File and folder names for downloads, readable in a file manager:
 * `<podcast>/<yyyy-mm-dd> <episode title>.<ext>`. Names are kept safe for FAT/exFAT SD cards
 * and short enough for Android's 255-byte limit.
 */
object DownloadNames {
    private val unsafe = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")
    private val spaces = Regex("\\s+")
    private val audioTypes = mapOf(
        "audio/mpeg" to "mp3",
        "audio/mp3" to "mp3",
        "audio/mp4" to "m4a",
        "audio/x-m4a" to "m4a",
        "audio/m4a" to "m4a",
        "audio/aac" to "aac",
        "audio/ogg" to "ogg",
        "audio/opus" to "opus",
        "audio/wav" to "wav",
        "audio/x-wav" to "wav",
        "audio/flac" to "flac",
        "video/mp4" to "mp4",
    )
    private val knownExtensions = audioTypes.values.toSet()

    fun folder(podcastTitle: String): String = clean(podcastTitle, 80).ifEmpty { "Podcast" }

    fun file(episodeTitle: String, publishedAt: Long?, audioUrl: String, audioType: String?): String {
        val date = publishedAt?.let { Instant.ofEpochMilli(it).atOffset(ZoneOffset.UTC).toLocalDate().toString() }
        val title = clean(episodeTitle, 120).ifEmpty { "Episode" }
        val name = listOfNotNull(date, title).joinToString(" ")
        return "$name.${extension(audioUrl, audioType)}"
    }

    fun extension(audioUrl: String, audioType: String?): String {
        val fromUrl = audioUrl.substringBefore('?').substringBefore('#').substringAfterLast('/')
            .substringAfterLast('.', "").lowercase()
        return fromUrl.takeIf { it in knownExtensions }
            ?: audioTypes[audioType?.substringBefore(';')?.trim()?.lowercase()]
            ?: "mp3"
    }

    private fun clean(text: String, maxChars: Int): String =
        text.replace(unsafe, " ").replace(spaces, " ").trim().trim('.').take(maxChars).trim()
}
