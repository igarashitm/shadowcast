package io.github.igarashitm.shadowcast.feed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PodcastPreviewTest {
    private fun episode(title: String, publishedAt: Long?, transcript: Boolean = false) = ParsedEpisode(
        guid = title,
        title = title,
        description = null,
        publishedAt = publishedAt,
        durationMs = 60_000,
        enclosure = null,
        artworkUrl = null,
        transcripts = if (transcript) {
            listOf(
                TranscriptLink("https://example.com/t.vtt", "text/vtt", null, null),
            )
        } else {
            emptyList()
        },
    )

    private fun feed(episodes: List<ParsedEpisode>) =
        ParsedFeed("Show", "Host", "About the show", "https://example.com", "https://example.com/art.jpg", episodes)

    @Test
    fun theLatestEpisodesComeNewestFirstWithUndatedOnesLast() {
        val episodes = (1..12).map { episode("e$it", it * 1_000L) } + episode("undated", null)
        val preview = PodcastPreview.of(feed(episodes.shuffled(java.util.Random(1))))
        assertEquals("Show", preview.title)
        assertEquals("Host", preview.author)
        assertEquals(13, preview.episodeCount)
        assertEquals((12 downTo 3).map { "e$it" }, preview.latest.map { it.title })
        assertEquals(60_000L, preview.latest.first().durationMs)
        assertEquals(
            "undated",
            PodcastPreview.of(feed(listOf(episode("undated", null), episode("e1", 1)))).latest.last().title,
        )
    }

    @Test
    fun anyEpisodeWithATranscriptMarksTheShow() {
        assertFalse(PodcastPreview.of(feed(listOf(episode("a", 1)))).hasTranscripts)
        assertTrue(PodcastPreview.of(feed(listOf(episode("a", 1), episode("b", 2, transcript = true)))).hasTranscripts)
    }
}
