package io.github.igarashitm.shadowcast.data

import androidx.room.withTransaction
import io.github.igarashitm.shadowcast.data.db.PodcastEntity
import io.github.igarashitm.shadowcast.data.db.PodcastWithCount
import io.github.igarashitm.shadowcast.data.db.ShadowcastDatabase
import io.github.igarashitm.shadowcast.debug.DebugLog
import io.github.igarashitm.shadowcast.download.AudioDownloader
import io.github.igarashitm.shadowcast.download.EpisodeDownloads
import io.github.igarashitm.shadowcast.download.UnsubscribePlan
import io.github.igarashitm.shadowcast.feed.FeedError
import io.github.igarashitm.shadowcast.feed.FeedException
import io.github.igarashitm.shadowcast.feed.FeedFetcher
import io.github.igarashitm.shadowcast.feed.FeedUrls
import io.github.igarashitm.shadowcast.feed.FeedValidators
import io.github.igarashitm.shadowcast.feed.FetchResult
import io.github.igarashitm.shadowcast.feed.ParsedFeed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** Subscriptions: adding a podcast by feed address, refreshing it, and removing it. */
class PodcastRepository(
    private val db: ShadowcastDatabase,
    private val fetcher: FeedFetcher,
    private val episodes: EpisodeStore,
    private val downloads: EpisodeDownloads,
    private val clock: () -> Long = System::currentTimeMillis,
    /** Where a new subscription's downloads join Up Next: the default in Settings (#78). */
    private val newQueueMode: () -> QueueMode = { QueueMode.End },
) {
    private val podcasts = db.podcasts()
    private val episodeDao = db.episodes()

    fun observePodcasts(): Flow<List<PodcastWithCount>> = podcasts.observeAll()

    fun observePodcast(id: Long): Flow<PodcastEntity?> = podcasts.observe(id)

    fun observeEpisodes(podcastId: Long): Flow<List<Episode>> =
        episodeDao.observeForPodcast(podcastId).map { list -> list.map { it.toEpisode() } }

    /**
     * Subscribes to the feed at [address] (anything [FeedUrls.normalize] accepts) and returns the
     * podcast's id. Subscribing again to the same feed returns the existing podcast.
     */
    suspend fun subscribe(address: String, fetchedFeed: FetchedFeed? = null): Long {
        val url = FeedUrls.normalize(address)
            ?: throw FeedException(FeedError.NotAnAddress)
        podcasts.findByFeedUrl(url)?.let { return it.id }
        val fetched = fetchedFeed?.takeIf { it.url == url }?.result
            ?: fetcher.fetch(url) as? FetchResult.Fetched
            ?: throw FeedException(FeedError.NoFeed)
        val feedUrl = fetched.movedTo ?: url
        podcasts.findByFeedUrl(feedUrl)?.let { return it.id }
        val id = save(null, fetched.feed, feedUrl, fetched.validators)
        newQueueMode().takeIf { it != QueueMode.End }?.let { podcasts.setQueueMode(id, it) }
        DebugLog.i(
            "Podcasts",
            "Subscribed to \"${fetched.feed.title}\" (${FeedUrls.forLog(
                feedUrl,
            )}), ${fetched.feed.episodes.size} episodes",
        )
        return id
    }

    /**
     * Fetches the podcast's feed again and merges new and changed episodes. Returns how many are new.
     * A failure is recorded on the podcast (shown on its page) and rethrown.
     */
    suspend fun refresh(podcastId: Long): Int {
        val podcast = podcasts.get(podcastId) ?: return 0
        val result = try {
            fetcher.fetch(podcast.feedUrl, FeedValidators(podcast.etag, podcast.lastModified))
        } catch (e: FeedException) {
            podcasts.setRefreshError(podcastId, e.reason.encode())
            throw e
        }
        if (result !is FetchResult.Fetched) {
            podcasts.update(podcast.copy(lastRefreshedAt = clock(), lastRefreshError = null))
            return 0
        }
        val feedUrl = result.movedTo?.takeIf { podcasts.findByFeedUrl(it) == null } ?: podcast.feedUrl
        if (feedUrl !=
            podcast.feedUrl
        ) {
            DebugLog.i(
                "Podcasts",
                "Feed moved permanently: ${FeedUrls.forLog(podcast.feedUrl)} -> ${FeedUrls.forLog(feedUrl)}",
            )
        }
        val before = episodeDao.listForPodcast(podcastId).size
        save(podcast, result.feed, feedUrl, result.validators)
        return episodeDao.listForPodcast(podcastId).size - before
    }

    /**
     * Marks the back catalog as played, keeping the [keep] newest episodes new, so automatic
     * downloads only take what comes next. Returns how many episodes were marked.
     */
    suspend fun markOlderPlayed(podcastId: Long, keep: Int): Int = episodeDao.markOlderPlayed(podcastId, keep, clock())

    suspend fun setAutoDownload(podcastId: Long, autoDownload: Boolean, keepLatest: Int) =
        podcasts.setAutoDownload(podcastId, autoDownload, keepLatest)

    suspend fun setQueueMode(podcastId: Long, mode: QueueMode) = podcasts.setQueueMode(podcastId, mode)

    /** Gives every podcast [mode] (#78), when the user applies a new default to the ones they follow. */
    suspend fun setQueueModeForAll(mode: QueueMode) = podcasts.setQueueModeForAll(mode)

    suspend fun setEpisodeSort(podcastId: Long, sort: EpisodeSort) = podcasts.setEpisodeSort(podcastId, sort)

    /** Sets the language of [podcastId]'s episodes (#59), or follows the feed again with null. */
    suspend fun setLanguage(podcastId: Long, language: String?) = podcasts.setLanguageOverride(podcastId, language)

    suspend fun queueMode(podcastId: Long): QueueMode = podcasts.get(podcastId)?.queueMode ?: QueueMode.End

    suspend fun unplayedCount(podcastId: Long): Int = episodeDao.unplayedCount(podcastId)

    /**
     * Fetches and parses the feed at [address] without saving anything, for the preview before
     * subscribing; [subscribe] takes the result so the feed isn't fetched twice.
     */
    suspend fun fetchForPreview(address: String): FetchedFeed {
        val url = FeedUrls.normalize(address) ?: throw FeedException(FeedError.NotAnAddress)
        val fetched = fetcher.fetch(url) as? FetchResult.Fetched ?: throw FeedException(FeedError.NoFeed)
        return FetchedFeed(url, fetched)
    }

    /** The subscribed podcast with the feed at [address] (or the address it moved to), if any. */
    suspend fun subscribedId(address: String, movedTo: String? = null): Long? =
        listOfNotNull(FeedUrls.normalize(address), movedTo).firstNotNullOfOrNull { podcasts.findByFeedUrl(it)?.id }

    suspend fun isSubscribed(address: String): Boolean =
        FeedUrls.normalize(address)?.let { podcasts.findByFeedUrl(it) } != null

    /**
     * Removes the podcast, its episodes, their downloads and their transcripts. The rows go first,
     * in one statement (episodes by cascade): from then on no refresh, automatic download or Up
     * Next can bring them back, while the cleanup that follows only touches the episodes that had
     * a download ([UnsubscribePlan]). A download still running finds its episode gone and drops
     * its file. Callers run this in the application's scope, since leaving the screen mustn't
     * stop it half-way.
     */
    suspend fun unsubscribe(podcastId: Long) {
        DebugLog.i("Podcasts", "Unsubscribing podcast $podcastId")
        val list = episodeDao.listForPodcast(podcastId)
        val parts = list.filter { it.download != null || it.downloadedBytes > 0 }
            .associate { it.id to downloads.targetFile(it)?.let(AudioDownloader::partFile) }
        val plan = UnsubscribePlan.of(list) { parts[it.id] }
        podcasts.delete(podcastId)
        for (id in plan.cancel) downloads.cancelWork(id)
        withContext(Dispatchers.IO) { for (file in plan.files) file.delete() }
        for (episode in list) episodes.deleteTranscript(episode.id)
        DebugLog.i(
            "Podcasts",
            "Unsubscribed podcast $podcastId (${list.size} episodes, ${plan.cancel.size} downloads cancelled, " +
                "${plan.files.size} files removed)",
        )
    }

    private suspend fun save(
        existing: PodcastEntity?,
        feed: ParsedFeed,
        feedUrl: String,
        validators: FeedValidators,
    ): Long = db.withTransaction {
        val now = clock()
        val podcast = FeedMerge.podcast(feed, feedUrl, validators, now, existing)
        val id = if (existing == null) podcasts.insert(podcast) else podcast.id.also { podcasts.update(podcast) }
        val changes = FeedMerge.episodes(id, feed, episodeDao.listForPodcast(id), now)
        episodeDao.insertAll(changes.inserted)
        episodeDao.updateAll(changes.updated)
        id
    }
}

/** A feed fetched from [url] (normalized) but not saved, as [PodcastRepository.fetchForPreview] returns it. */
class FetchedFeed(val url: String, val result: FetchResult.Fetched)
