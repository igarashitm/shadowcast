package io.github.igarashitm.shadowcast.data

import io.github.igarashitm.shadowcast.data.db.PodcastEntity
import io.github.igarashitm.shadowcast.feed.Enclosure
import io.github.igarashitm.shadowcast.feed.FeedPerson
import io.github.igarashitm.shadowcast.feed.FeedValidators
import io.github.igarashitm.shadowcast.feed.ParsedEpisode
import io.github.igarashitm.shadowcast.feed.ParsedFeed
import io.github.igarashitm.shadowcast.feed.TranscriptLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedMergeTest {
    private fun item(
        guid: String?,
        title: String = "Episode $guid",
        url: String? = "https://x/$guid.mp3",
        duration: Long? = 60_000,
    ) = ParsedEpisode(
        guid = guid,
        title = title,
        description = null,
        publishedAt = 1_000L,
        durationMs = duration,
        enclosure = url?.let { Enclosure(it, "audio/mpeg", null) },
        artworkUrl = null,
        transcripts = emptyList(),
    )

    private fun feed(vararg items: ParsedEpisode) = ParsedFeed("Show", "Host", "About", null, null, items.toList())

    @Test
    fun insertsNewEpisodes() {
        val changes = FeedMerge.episodes(7, feed(item("a"), item("b")), existing = emptyList(), now = 5L)

        assertEquals(2, changes.inserted.size)
        assertTrue(changes.updated.isEmpty())
        val a = changes.inserted[0]
        assertEquals(FeedMerge.episodeId(7, "guid:a"), a.id)
        assertEquals(7L, a.podcastId)
        assertEquals("guid:a", a.feedKey)
        assertEquals("https://x/a.mp3", a.audioUrl)
        assertEquals(60_000L, a.durationMs)
        assertEquals(5L, a.addedAt)
        assertEquals(null, a.lastOpenedAt)
    }

    @Test
    fun keepsThePersonsOfTheShowAndItsEpisodes() {
        val guest = FeedPerson("Casey Guest", "guest")
        val parsed = feed(item("a").copy(persons = listOf(guest))).copy(persons = listOf(FeedPerson("Alex Example")))

        val episode = FeedMerge.episodes(7, parsed, existing = emptyList(), now = 5L).inserted.single()
        val podcast = FeedMerge.podcast(parsed, "https://show", FeedValidators(), 5L, null)

        assertEquals(listOf(guest), FeedPerson.decode(episode.persons))
        assertEquals(listOf(FeedPerson("Alex Example")), FeedPerson.decode(podcast.persons))
    }

    @Test
    fun refetchingSameFeedChangesNothing() {
        val first = FeedMerge.episodes(7, feed(item("a"), item(null, title = "No guid")), emptyList(), now = 5L)

        val again = FeedMerge.episodes(7, feed(item("a"), item(null, title = "No guid")), first.inserted, now = 9L)

        assertTrue(again.inserted.isEmpty())
        assertTrue(again.updated.isEmpty())
    }

    @Test
    fun updatesMetadataButKeepsUserState() {
        val stored = FeedMerge.episodes(7, feed(item("a")), emptyList(), now = 5L).inserted.single()
            .copy(
                positionMs = 30_000,
                lastOpenedAt = 6L,
                transcribedMs = 20_000,
                localUri = "file:///a.mp3",
                durationMs = 61_234,
                playedAt = 7L,
            )

        val changes = FeedMerge.episodes(
            7,
            feed(item("a", title = "Renamed", url = "https://cdn/a2.mp3")),
            listOf(stored),
            now = 9L,
        )

        val updated = changes.updated.single()
        assertEquals("Renamed", updated.title)
        assertEquals("https://cdn/a2.mp3", updated.audioUrl)
        assertEquals(30_000L, updated.positionMs)
        assertEquals(6L, updated.lastOpenedAt)
        assertEquals(20_000L, updated.transcribedMs)
        assertEquals("file:///a.mp3", updated.localUri)
        assertEquals(61_234L, updated.durationMs)
        assertEquals(5L, updated.addedAt)
        assertEquals(7L, updated.playedAt)
    }

    @Test
    fun ignoresDuplicateItemsInOneFeed() {
        val changes = FeedMerge.episodes(7, feed(item("a"), item("a", title = "Dup")), emptyList(), now = 5L)

        assertEquals("Episode a", changes.inserted.single().title)
    }

    @Test
    fun keepsKnownDurationWhenFeedHasNone() {
        val stored = FeedMerge.episodes(7, feed(item("a")), emptyList(), now = 5L).inserted.single()

        val changes = FeedMerge.episodes(7, feed(item("a", duration = null)), listOf(stored), now = 9L)

        assertTrue(changes.updated.isEmpty())
    }

    @Test
    fun episodesWithoutArtworkUsePodcastArtwork() {
        val own = item("a").copy(artworkUrl = "https://x/a.jpg")
        val feed = ParsedFeed("Show", null, null, null, "https://x/show.jpg", listOf(own, item("b")))

        val (a, b) = FeedMerge.episodes(7, feed, emptyList(), now = 5L).inserted

        assertEquals("https://x/a.jpg", a.artworkUrl)
        assertEquals("https://x/show.jpg", b.artworkUrl)
    }

    @Test
    fun idsDependOnPodcastAndKey() {
        assertEquals(FeedMerge.episodeId(1, "guid:a"), FeedMerge.episodeId(1, "guid:a"))
        assertNotEquals(FeedMerge.episodeId(1, "guid:a"), FeedMerge.episodeId(2, "guid:a"))
        assertNotEquals(FeedMerge.episodeId(1, "guid:a"), FeedMerge.episodeId(1, "guid:b"))
    }

    @Test
    fun buildsPodcastKeepingIdAndSubscriptionDate() {
        val existing = PodcastEntity(3, "https://old", "Old", null, null, null, null, "e0", null, 100L, 100L)
            .copy(lastRefreshError = "offline", autoDownload = false, keepLatest = 5)

        val podcast = FeedMerge.podcast(
            feed(),
            "https://new",
            FeedValidators("e1", "lm"),
            now = 200L,
            existing = existing,
        )

        assertEquals(
            PodcastEntity(3, "https://new", "Show", "Host", "About", null, null, "e1", "lm", 100L, 200L)
                .copy(autoDownload = false, keepLatest = 5),
            podcast,
        )
        assertEquals(0L, FeedMerge.podcast(feed(), "https://new", FeedValidators(), 200L, null).id)
    }

    @Test
    fun storesTheBestPublisherTranscript() {
        val links = listOf(
            TranscriptLink("https://x/a.html", "text/html", null, null),
            TranscriptLink("https://x/a.vtt", "text/vtt", "en", "captions"),
        )
        val stored = FeedMerge.episodes(7, feed(item("a").copy(transcripts = links)), emptyList(), now = 5L)
            .inserted.single()

        assertEquals("https://x/a.vtt", stored.transcriptUrl)
        assertEquals("text/vtt", stored.transcriptType)
        assertEquals(null, stored.textTranscriptUrl)

        val removed = FeedMerge.episodes(7, feed(item("a")), listOf(stored), now = 9L).updated.single()
        assertEquals(null, removed.transcriptUrl)
    }

    @Test
    fun keepsAnUntimedTranscriptOnlyWithoutATimedOne() {
        val html = TranscriptLink("https://changelog.com/podcast/600/transcript", "text/html", null, null)
        val stored = FeedMerge.episodes(7, feed(item("a").copy(transcripts = listOf(html))), emptyList(), now = 5L)
            .inserted.single()

        assertEquals(null, stored.transcriptUrl)
        assertEquals(html.url, stored.textTranscriptUrl)
        assertEquals("text/html", stored.textTranscriptType)
    }
}
