package io.github.igarashitm.shadowcast.data

import io.github.igarashitm.shadowcast.data.db.EpisodeEntity
import io.github.igarashitm.shadowcast.data.db.PodcastEntity
import io.github.igarashitm.shadowcast.feed.FeedPerson
import io.github.igarashitm.shadowcast.feed.FeedValidators
import io.github.igarashitm.shadowcast.feed.ParsedEpisode
import io.github.igarashitm.shadowcast.feed.ParsedFeed
import io.github.igarashitm.shadowcast.feed.ShowFilters
import io.github.igarashitm.shadowcast.language.Languages
import io.github.igarashitm.shadowcast.transcript.PublisherTranscript
import io.github.igarashitm.shadowcast.transcript.TextTranscript
import java.security.MessageDigest

/**
 * Merges a fetched feed into what's stored, without ever touching what belongs to the user
 * (position, transcript progress, downloads). Episodes that disappear from the feed are kept:
 * many feeds only list their latest items, and the user may still be listening to an older one.
 */
object FeedMerge {
    data class EpisodeChanges(val inserted: List<EpisodeEntity>, val updated: List<EpisodeEntity>)

    fun podcast(
        feed: ParsedFeed,
        feedUrl: String,
        validators: FeedValidators,
        now: Long,
        existing: PodcastEntity?,
    ): PodcastEntity {
        val base = existing ?: PodcastEntity(
            feedUrl = feedUrl,
            title = feed.title,
            author = null,
            description = null,
            link = null,
            artworkUrl = null,
            etag = null,
            lastModified = null,
            subscribedAt = now,
            lastRefreshedAt = null,
        )
        return base.copy(
            feedUrl = feedUrl,
            title = feed.title,
            author = feed.author,
            description = feed.description,
            link = feed.link,
            artworkUrl = feed.artworkUrl,
            etag = validators.etag,
            lastModified = validators.lastModified,
            lastRefreshedAt = now,
            lastRefreshError = null,
            categories = feed.categories.joinToString(", ").ifEmpty { null },
            language = feed.language?.lowercase(),
            persons = FeedPerson.encode(feed.persons),
        )
    }

    fun episodes(podcastId: Long, feed: ParsedFeed, existing: List<EpisodeEntity>, now: Long): EpisodeChanges {
        val byKey = existing.filter { it.feedKey != null }.associateBy { it.feedKey }
        val inserted = mutableListOf<EpisodeEntity>()
        val updated = mutableListOf<EpisodeEntity>()
        val seen = mutableSetOf<String>()
        for (item in feed.episodes) {
            val key = item.key
            if (!seen.add(key)) continue
            val stored = byKey[key]
            if (stored == null) {
                inserted +=
                    fromFeed(
                        item,
                        EpisodeEntity(id = episodeId(podcastId, key), title = item.title, addedAt = now),
                        podcastId,
                        feed.artworkUrl,
                        feedLanguage(feed),
                    )
            } else {
                val merged = fromFeed(item, stored, podcastId, feed.artworkUrl, feedLanguage(feed))
                if (merged != stored) updated += merged
            }
        }
        return EpisodeChanges(inserted, updated)
    }

    /**
     * The language publisher transcripts are chosen in: the feed's, or English when it states none
     * (as before #59). A language the user sets on the podcast applies to transcription and
     * lookups; transcripts already chosen stay as they are.
     */
    private fun feedLanguage(feed: ParsedFeed): String = ShowFilters.baseLanguage(feed.language) ?: Languages.ENGLISH

    /**
     * A duration measured from downloaded audio beats the feed's, which is often rounded or wrong.
     * Episodes without their own artwork get the podcast's, so lists, the player and the lock screen
     * have one URL to show.
     */
    private fun fromFeed(
        item: ParsedEpisode,
        base: EpisodeEntity,
        podcastId: Long,
        podcastArtwork: String?,
        language: String,
    ): EpisodeEntity {
        val measured = base.durationMs.takeIf { base.localUri != null && it > 0 }
        val transcript = PublisherTranscript.choose(item.transcripts, language)
        val untimed = if (transcript == null) TextTranscript.choose(item.transcripts, language) else null
        return base.copy(
            podcastId = podcastId,
            feedKey = item.key,
            title = item.title,
            description = item.description,
            publishedAt = item.publishedAt,
            audioUrl = item.enclosure?.url,
            audioType = item.enclosure?.type,
            audioBytes = item.enclosure?.lengthBytes,
            artworkUrl = item.artworkUrl ?: podcastArtwork,
            durationMs = measured ?: item.durationMs ?: base.durationMs,
            transcriptUrl = transcript?.url,
            transcriptType = transcript?.type,
            textTranscriptUrl = untimed?.url,
            textTranscriptType = untimed?.type,
            chaptersUrl = item.chaptersUrl,
            persons = FeedPerson.encode(item.persons),
        )
    }

    /** Stable per podcast and episode key, so it survives feed address changes and re-subscribing. */
    fun episodeId(podcastId: Long, key: String): String = "p$podcastId-" +
        MessageDigest.getInstance("SHA-1").digest(key.toByteArray()).take(8).joinToString("") { "%02x".format(it) }
}
