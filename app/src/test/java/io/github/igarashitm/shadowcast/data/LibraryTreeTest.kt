package io.github.igarashitm.shadowcast.data

import io.github.igarashitm.shadowcast.data.LibraryTree.Entry
import io.github.igarashitm.shadowcast.data.LibraryTree.Node
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LibraryTreeTest {
    private fun episode(
        id: String,
        podcast: Long?,
        published: Long,
        downloaded: Boolean = true,
        played: Boolean = false,
        position: Long = 0,
    ) = Episode(
        id = id,
        title = id,
        uri = null,
        audioUrl = if (downloaded) "file" else null,
        durationMs = 60_000,
        podcastId = podcast,
        publishedAt = published,
        playedAt = if (played) 1 else null,
        positionMs = position,
    )

    private val a1 = episode("a1", 1, 100)
    private val a2 = episode("a2", 1, 200, played = true)
    private val b1 = episode("b1", 2, 150, position = 5_000)
    private val streamOnly = episode("c1", 3, 300, downloaded = false)
    private val library = LibraryTree.Library(
        upNext = listOf(b1, streamOnly, a1),
        downloads = listOf(a1, a2, b1),
        recent = listOf(a2, a1, a1),
        podcasts = listOf(
            LibraryTree.PodcastFolder(2, "beta talks", null),
            LibraryTree.PodcastFolder(1, "Alpha Show", "https://x/a.jpg"),
            LibraryTree.PodcastFolder(3, "Nothing downloaded", null),
        ),
    )

    private fun ids(node: Node) = LibraryTree.children(node, library) { it.audioUrl != null }?.map {
        when (it) {
            is Entry.Folder -> it.id
            is Entry.Playable -> it.episode.id
        }
    }

    @Test
    fun idsRoundTripAndEpisodesKeepTheirOwnId() {
        assertEquals(Node.Root, LibraryTree.parse(LibraryTree.ROOT))
        assertEquals(Node.Podcast(42), LibraryTree.parse(LibraryTree.podcastId(42)))
        assertEquals(Node.Episode("abc123"), LibraryTree.parse("abc123"))
        assertNull(LibraryTree.parse("@unknown"))
        assertNull(LibraryTree.parse("@podcast/x"))
        assertNull(LibraryTree.parse(""))
    }

    @Test
    fun theTreeListsOnlyPlayableEpisodes() {
        assertEquals(LibraryTree.TOP, ids(Node.Root))
        assertEquals("Up Next keeps its order, without what isn't downloaded", listOf("b1", "a1"), ids(Node.UpNext))
        assertEquals("newest first", listOf("a2", "b1", "a1"), ids(Node.Downloads))
        assertEquals("no duplicates", listOf("a2", "a1"), ids(Node.Recent))
        assertEquals("podcasts with downloads, by title", listOf("@podcast/1", "@podcast/2"), ids(Node.Podcasts))
        assertEquals(listOf("a2", "a1"), ids(Node.Podcast(1)))
        assertNull(ids(Node.Podcast(9)))
        assertNull(ids(Node.Episode("a1")))
    }

    @Test
    fun episodesCarryTheirPlayedState() {
        assertEquals(LibraryTree.Completion.PLAYED, LibraryTree.completion(a2))
        assertEquals(LibraryTree.Completion.PARTLY_PLAYED, LibraryTree.completion(b1))
        assertEquals(LibraryTree.Completion.NOT_PLAYED, LibraryTree.completion(a1))
    }

    @Test
    fun voiceRequestsFindEpisodesByTitleOrPodcast() {
        val search = { q: String -> LibraryTree.search(q, library) { it.audioUrl != null }.map { it.id } }
        assertEquals("Up Next first", listOf("b1", "a1", "a2"), search(""))
        assertEquals(listOf("a1", "a2"), search("alpha"))
        assertEquals(listOf("b1"), search("Beta TALKS"))
        assertEquals(listOf("a2"), search("a2 alpha"))
        assertEquals(emptyList<String>(), search("gamma"))
    }
}
