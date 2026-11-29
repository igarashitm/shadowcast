package io.github.igarashitm.shadowcast.data

/**
 * The browsable library Android Auto and other media browsers show (#48): Up Next, Downloads,
 * Podcasts (each with its downloaded episodes) and Recent. Lists only, no transcripts: a car screen
 * is for listening. Only downloaded episodes are playable, as in the app, so only they are listed.
 *
 * An episode's media id is its episode id, as for the player, so the playback service saves its
 * position the same way; folders get ids starting with [FOLDER_PREFIX], which episode ids never do.
 */
object LibraryTree {
    const val FOLDER_PREFIX = "@"
    const val ROOT = "@root"
    const val UP_NEXT = "@upnext"
    const val DOWNLOADS = "@downloads"
    const val PODCASTS = "@podcasts"
    const val RECENT = "@recent"
    private const val PODCAST = "@podcast/"

    /** Car screens show long lists badly, and Auto pages them anyway. */
    const val MAX_ITEMS = 100

    sealed interface Node {
        data object Root : Node

        data object UpNext : Node

        data object Downloads : Node

        data object Podcasts : Node

        data object Recent : Node

        data class Podcast(val id: Long) : Node

        data class Episode(val id: String) : Node
    }

    fun podcastId(id: Long) = "$PODCAST$id"

    fun parse(id: String): Node? = when {
        id == ROOT -> Node.Root
        id == UP_NEXT -> Node.UpNext
        id == DOWNLOADS -> Node.Downloads
        id == PODCASTS -> Node.Podcasts
        id == RECENT -> Node.Recent
        id.startsWith(PODCAST) -> id.removePrefix(PODCAST).toLongOrNull()?.let(Node::Podcast)
        id.startsWith(FOLDER_PREFIX) || id.isBlank() -> null
        else -> Node.Episode(id)
    }

    /** A podcast as a folder: its id, title and artwork. */
    data class PodcastFolder(val id: Long, val title: String, val artworkUrl: String?)

    /** What the tree is built from, read from the library when a browser asks. */
    data class Library(
        val upNext: List<Episode>,
        val downloads: List<Episode>,
        val recent: List<Episode>,
        val podcasts: List<PodcastFolder>,
    )

    /** One entry in a list: a folder (its [id]; the service words its title) or a playable episode. */
    sealed interface Entry {
        data class Folder(val id: String, val podcast: PodcastFolder? = null) : Entry

        data class Playable(val episode: Episode) : Entry
    }

    val TOP = listOf(UP_NEXT, DOWNLOADS, PODCASTS, RECENT)

    /**
     * [node]'s entries, at most [MAX_ITEMS]; null for an episode or an unknown podcast. An episode
     * is [playable] when its audio is on the device.
     */
    fun children(node: Node, library: Library, playable: (Episode) -> Boolean = { it.uri != null }): List<Entry>? {
        fun list(episodes: List<Episode>): List<Entry> =
            episodes.filter(playable).distinctBy { it.id }.take(MAX_ITEMS).map { Entry.Playable(it) }
        return when (node) {
            Node.Root -> TOP.map { Entry.Folder(it) }

            Node.UpNext -> list(library.upNext)

            Node.Downloads -> list(library.downloads.sortedByDescending { it.publishedAt ?: 0 })

            Node.Recent -> list(library.recent)

            Node.Podcasts ->
                library.podcasts
                    .filter { p -> library.downloads.any { it.podcastId == p.id && playable(it) } }
                    .sortedBy { it.title.lowercase() }
                    .take(MAX_ITEMS)
                    .map { Entry.Folder(podcastId(it.id), it) }

            is Node.Podcast -> library.podcasts.firstOrNull { it.id == node.id }?.let {
                list(
                    library.downloads.filter { e ->
                        e.podcastId == node.id
                    }.sortedByDescending { e -> e.publishedAt ?: 0 },
                )
            }

            is Node.Episode -> null
        }
    }

    /**
     * Episodes for a voice request ("play … on Shadowcast" in the car): those whose title or
     * podcast contains every word of [query], Up Next first, then the newest; a blank query
     * ("play Shadowcast") is Up Next, else the most recent episode.
     */
    fun search(query: String, library: Library, playable: (Episode) -> Boolean = { it.uri != null }): List<Episode> {
        val ordered = (library.upNext + library.recent + library.downloads.sortedByDescending { it.publishedAt ?: 0 })
            .filter(playable)
            .distinctBy { it.id }
        val words = query.lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isEmpty()) return ordered.take(MAX_ITEMS)
        val titles = library.podcasts.associate { it.id to it.title.lowercase() }
        return ordered.filter { e ->
            val text = e.title.lowercase() + " " + titles[e.podcastId].orEmpty()
            words.all { it in text }
        }.take(MAX_ITEMS)
    }

    enum class Completion { NOT_PLAYED, PARTLY_PLAYED, PLAYED }

    /** For the played mark car screens show on an episode. */
    fun completion(episode: Episode): Completion = when {
        episode.playedAt != null -> Completion.PLAYED
        episode.positionMs > 0 -> Completion.PARTLY_PLAYED
        else -> Completion.NOT_PLAYED
    }
}
