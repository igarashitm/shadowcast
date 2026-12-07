package io.github.igarashitm.shadowcast.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SyncFormatTest {
    private val key = EpisodeKey("https://example.com/feed.xml", "guid-1")

    @Test
    fun aSyncFileReadsBackAsWritten() {
        val file = SyncFile(
            device = "d1",
            writtenAt = 123,
            label = "Pixel 8",
            writes = 42,
            podcasts = mapOf(
                "https://example.com/feed.xml" to PodcastRecord(
                    subscribed = Stamped(true, 1, "d1"),
                    sort = Stamped("OldestFirst", 2, "d2"),
                    autoDownload = Stamped(AutoDownload(false, 5), 3, "d1"),
                    language = Stamped(null, 4, "d1"),
                ),
                "https://old.example.com/feed" to PodcastRecord(
                    Stamped(false, 5, "d2"),
                    movedTo = "https://example.com/feed.xml",
                ),
            ),
            episodes = mapOf(
                key to EpisodeRecord(Stamped(true, 6, "d1"), Stamped(42_000L, 7, "d2"), Stamped(5L, 5, "d2")),
                EpisodeKey("https://example.com/feed.xml", "guid-2") to EpisodeRecord(opened = Stamped(null, 9, "d1")),
            ),
            upNext = Stamped(listOf(key), 8, "d1"),
        )
        assertEquals(file, SyncFormat.decode(SyncFormat.encode(file)))
        assertEquals(SyncFile("d", 1), SyncFormat.decode(SyncFormat.encode(SyncFile("d", 1))))
        val shared = listOf(file, SyncFile("d0", 5, "Lenovo TB336FU", 3))
        assertEquals(shared.sortedBy { it.device }, SyncFormat.decodeShared(SyncFormat.encodeShared(shared)))
    }

    @Test
    fun theLocalStateReadsBackWithoutDefaultEpisodes() {
        val other = EpisodeKey("https://example.com/feed.xml", "guid-2")
        val opened = EpisodeKey("https://example.com/feed.xml", "guid-3")
        val state = LocalState(
            podcasts = mapOf(
                "https://example.com/feed.xml" to LocalPodcast("NewestFirst", AutoDownload(true, 3), "ja", 9),
            ),
            episodes = mapOf(
                key to LocalEpisode(true, 5),
                other to LocalEpisode(false, 0),
                opened to LocalEpisode(false, 0, openedAt = 77),
            ),
            upNext = listOf(other, key),
        )
        assertEquals(
            state.copy(episodes = mapOf(key to LocalEpisode(true, 5), opened to LocalEpisode(false, 0, openedAt = 77))),
            SyncFormat.decodeLocal(SyncFormat.encodeLocal(state)),
        )
    }

    @Test
    fun otherDataAndNewerFormatsAreRejected() {
        assertThrows(SyncFormatException::class.java) { SyncFormat.decode("not json") }
        assertThrows(SyncFormatException::class.java) {
            SyncFormat.decode("""{"format": 99, "device": "d", "writtenAt": 1}""")
        }
        assertThrows(SyncFormatException::class.java) { SyncFormat.decode("""{"format": 1}""") }
    }

    @Test
    fun aFileFromBeforeRecentSyncedStillReads() {
        val old = """{"format": 1, "device": "d", "writtenAt": 1, "episodes": [
            {"feedUrl": "https://example.com/feed.xml", "item": "guid-1", "played": {"v": true, "at": 2, "d": "d"}}
        ]}"""
        assertEquals(EpisodeRecord(played = Stamped(true, 2, "d")), SyncFormat.decode(old).episodes.getValue(key))
        val oldLocal = """{"format": 1, "episodes": [
            {"feedUrl": "https://example.com/feed.xml", "item": "guid-1", "played": true, "positionMs": 3}
        ]}"""
        assertEquals(LocalEpisode(true, 3), SyncFormat.decodeLocal(oldLocal).episodes.getValue(key))
    }
}
