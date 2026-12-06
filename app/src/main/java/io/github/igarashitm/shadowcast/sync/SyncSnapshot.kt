package io.github.igarashitm.shadowcast.sync

import io.github.igarashitm.shadowcast.data.db.EpisodeEntity
import io.github.igarashitm.shadowcast.data.db.PodcastEntity

/**
 * The library as sync sees it ([LocalState]): subscriptions by feed URL, and podcast episodes by
 * feed URL and the feed's own key, the same on every device. Episodes without one (opened files, a
 * feed item with no key) aren't synced, and Up Next keeps only the episodes sync knows. [ids] maps
 * each key back to this device's episode id, to apply what the merge decides.
 */
data class SyncSnapshot(val local: LocalState, val ids: Map<EpisodeKey, String>) {
    /** The sync key of [episodeId] (the episode in the player), when sync knows it. */
    fun keyOf(episodeId: String?): EpisodeKey? =
        episodeId?.let { id -> ids.entries.firstOrNull { it.value == id }?.key }?.takeIf { it in local.episodes }

    companion object {
        fun of(podcasts: List<PodcastEntity>, episodes: List<EpisodeEntity>, queueIds: List<String>): SyncSnapshot {
            val urls = podcasts.associate { it.id to it.feedUrl }
            val keys = HashMap<String, EpisodeKey>()
            val local = HashMap<EpisodeKey, LocalEpisode>()
            for (e in episodes) {
                val url = e.podcastId?.let(urls::get) ?: continue
                val key = EpisodeKey(url, e.feedKey ?: continue)
                keys[e.id] = key
                local[key] = LocalEpisode(e.playedAt != null, e.positionMs, e.playedAt, e.lastOpenedAt)
            }
            val state = LocalState(
                podcasts = podcasts.associate {
                    it.feedUrl to LocalPodcast(
                        sort = it.episodeSort.name,
                        autoDownload = AutoDownload(it.autoDownload, it.keepLatest),
                        language = it.languageOverride,
                        subscribedAt = it.subscribedAt,
                    )
                },
                episodes = local,
                upNext = queueIds.mapNotNull(keys::get),
            )
            return SyncSnapshot(state, keys.entries.associate { (id, key) -> key to id })
        }
    }
}
