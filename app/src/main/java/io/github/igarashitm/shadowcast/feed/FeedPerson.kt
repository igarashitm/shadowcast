package io.github.igarashitm.shadowcast.feed

/**
 * A Podcasting 2.0 `<podcast:person>`: someone the feed says is on the show (channel) or in an
 * episode (item), with their role ("host", "guest", …; the spec's default is "host"). Used as
 * candidate names for the speakers (#77).
 */
data class FeedPerson(val name: String, val role: String = HOST) {
    val isHost: Boolean get() = role == HOST

    companion object {
        const val HOST = "host"

        /** One line per person, "role<TAB>name", for a database column; null when there are none. */
        fun encode(persons: List<FeedPerson>): String? =
            persons.takeIf { it.isNotEmpty() }?.joinToString("\n") { "${it.role}\t${it.name}" }

        fun decode(encoded: String?): List<FeedPerson> = encoded.orEmpty().lines().mapNotNull { line ->
            val tab = line.indexOf('\t')
            if (tab <= 0 || tab == line.lastIndex) null else FeedPerson(line.substring(tab + 1), line.substring(0, tab))
        }
    }
}
