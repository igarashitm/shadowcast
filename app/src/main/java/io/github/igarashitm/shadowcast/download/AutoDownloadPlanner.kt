package io.github.igarashitm.shadowcast.download

import io.github.igarashitm.shadowcast.data.db.EpisodeEntity

/**
 * Decides which episodes to download automatically and which played downloads to remove.
 *
 * Per podcast, the [PodcastRule.keepLatest] newest unplayed episodes should be on the device; older
 * episodes are never fetched automatically, so subscribing to a long back catalog doesn't download
 * it. Played and failed episodes are skipped: an episode is never downloaded twice by itself.
 * The storage limit counts what is already downloaded plus what would be added.
 */
object AutoDownloadPlanner {
    data class PodcastRule(val podcastId: Long, val autoDownload: Boolean, val keepLatest: Int)

    data class Plan(val download: List<String>, val delete: List<String>, val skippedForSpace: Int)

    fun plan(
        rules: List<PodcastRule>,
        episodes: List<EpisodeEntity>,
        downloadedBytes: (EpisodeEntity) -> Long,
        storageLimitBytes: Long?,
        deletePlayedAfterMs: Long?,
        now: Long,
    ): Plan {
        val delete = if (deletePlayedAfterMs == null) {
            emptyList()
        } else {
            episodes.filter { e ->
                e.podcastId != null && e.localUri != null && e.playedAt?.let { now - it >= deletePlayedAfterMs } == true
            }
        }
        val deleteIds = delete.map { it.id }.toSet()
        var used = episodes.filter { it.localUri != null && it.id !in deleteIds }.sumOf(downloadedBytes)

        val wanted = rules.filter { it.autoDownload && it.keepLatest > 0 }.flatMap { rule ->
            episodes.asSequence()
                .filter { it.podcastId == rule.podcastId && it.playedAt == null && it.audioUrl != null }
                .sortedWith(newestFirst)
                .take(rule.keepLatest)
                .filter { it.localUri == null && it.download == null }
                .toList()
        }.sortedWith(newestFirst)

        val download = mutableListOf<String>()
        var skipped = 0
        for (episode in wanted) {
            val size = episode.audioBytes ?: ESTIMATED_BYTES
            if (storageLimitBytes != null && used + size > storageLimitBytes) {
                skipped++
                continue
            }
            used += size
            download += episode.id
        }
        return Plan(download, delete.map { it.id }, skipped)
    }

    private val newestFirst = compareByDescending<EpisodeEntity> { it.publishedAt ?: Long.MIN_VALUE }
        .thenByDescending { it.addedAt }

    /** Assumed size when the feed doesn't say: about an hour of 128 kbit/s audio. */
    const val ESTIMATED_BYTES = 60L * 1024 * 1024
}
