package io.github.igarashitm.shadowcast.playback

import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaConstants
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import io.github.igarashitm.shadowcast.AppContainer
import io.github.igarashitm.shadowcast.R
import io.github.igarashitm.shadowcast.data.Episode
import io.github.igarashitm.shadowcast.data.LibraryTree
import io.github.igarashitm.shadowcast.data.PlaybackResumption
import io.github.igarashitm.shadowcast.data.PlayedRules
import io.github.igarashitm.shadowcast.debug.DebugLog
import io.github.igarashitm.shadowcast.transcript.PhraseNavigation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * The playback service's library session callbacks (#48): who may connect ([ControllerPolicy]),
 * the custom commands (hands-free shadowing, #66, and repeat phrase), the browse tree for Android
 * Auto and other browsers ([LibraryTree]), and playing a browsed episode, resolved here from its
 * id so browse items never carry the file's URI.
 */
@OptIn(UnstableApi::class)
class LibraryCallback(
    private val service: PlaybackService,
    private val container: AppContainer,
    private val scope: CoroutineScope,
) : MediaLibrarySession.Callback {
    override fun onConnect(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
    ): MediaSession.ConnectionResult {
        val caller = ControllerSignatures.caller(service, controller.packageName, controller.uid, controller.isTrusted)
        val verdict = ControllerPolicy.judge(caller, ControllerSignatures.host(service))
        if (!verdict.allowed) {
            val certificates = if (verdict == ControllerPolicy.Verdict.UNKNOWN_SIGNATURE) {
                " with unknown certificates ${caller.signatures(controller.packageName)}"
            } else {
                ""
            }
            DebugLog.w(
                TAG,
                "Rejected a media controller from ${controller.packageName} (uid ${controller.uid})$certificates",
            )
            return MediaSession.ConnectionResult.reject()
        }
        DebugLog.i(TAG, "Media controller connected: ${controller.packageName} ($verdict)")
        return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
            .setAvailableSessionCommands(
                MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon()
                    .add(PlaybackService.TOGGLE_SHADOWING)
                    .add(PlaybackService.REPEAT_PHRASE)
                    .build(),
            )
            .build()
    }

    override fun onCustomCommand(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
        customCommand: SessionCommand,
        args: Bundle,
    ): ListenableFuture<SessionResult> {
        when (customCommand.customAction) {
            PlaybackService.TOGGLE_SHADOWING.customAction ->
                container.settings.update { it.copy(shadowing = !it.shadowing) }

            PlaybackService.REPEAT_PHRASE.customAction -> {
                val player = session.player
                val segments = container.nowPlaying.phrases(player.currentMediaItem?.mediaId)?.segments.orEmpty()
                val i = PhraseNavigation.current(segments, player.currentPosition)
                if (i != null) player.seekTo(segments[i].startMs) else player.seekBack()
            }

            else -> return Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
        }
        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
    }

    override fun onGetLibraryRoot(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        params: LibraryParams?,
    ): ListenableFuture<LibraryResult<MediaItem>> =
        Futures.immediateFuture(LibraryResult.ofItem(folder(LibraryTree.ROOT), params))

    override fun onGetChildren(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        parentId: String,
        page: Int,
        pageSize: Int,
        params: LibraryParams?,
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = async {
        val node = LibraryTree.parse(parentId) ?: return@async LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
        val library = library()
        val entries = LibraryTree.children(node, library)
            ?: return@async LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
        val titles = library.podcasts.associate { it.id to it.title }
        val items = entries.map { entry ->
            when (entry) {
                is LibraryTree.Entry.Folder -> folder(entry.id, entry.podcast, browser.packageName)

                is LibraryTree.Entry.Playable -> browsable(
                    entry.episode,
                    titles[entry.episode.podcastId],
                    browser.packageName,
                )
            }
        }
        val from = (page * pageSize).coerceAtMost(items.size)
        LibraryResult.ofItemList(items.subList(from, (from + pageSize).coerceAtMost(items.size)), params)
    }

    override fun onGetItem(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        mediaId: String,
    ): ListenableFuture<LibraryResult<MediaItem>> = async {
        when (val node = LibraryTree.parse(mediaId)) {
            null -> LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)

            is LibraryTree.Node.Episode -> container.episodes.get(node.id)
                ?.let { LibraryResult.ofItem(browsable(it, null, browser.packageName), null) }
                ?: LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)

            else -> LibraryResult.ofItem(folder(mediaId), null)
        }
    }

    /**
     * Items a controller wants played: the app's own come with their URI already; a browsed
     * episode comes as its id only and is resolved here, starting where it was left, like opening
     * it in the app.
     */
    override fun onSetMediaItems(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        mediaItems: MutableList<MediaItem>,
        startIndex: Int,
        startPositionMs: Long,
    ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = async {
        if (mediaItems.all { it.localConfiguration != null }) {
            return@async MediaSession.MediaItemsWithStartPosition(mediaItems, startIndex, startPositionMs)
        }
        val episodes = mediaItems.flatMap { item ->
            val query = item.requestMetadata.searchQuery
            if (item.mediaId.isEmpty() && query != null) {
                LibraryTree.search(query, library()).take(1)
            } else {
                listOfNotNull(container.episodes.get(item.mediaId))
            }
        }
        val resolved = episodes.mapNotNull { PlaybackItems.of(it) }
        if (resolved.isEmpty()) throw IllegalArgumentException("Nothing playable in ${mediaItems.map { it.mediaId }}")
        val first = episodes.first { it.uri != null }
        container.episodes.markOpened(first.id)
        val start = if (startPositionMs == C.TIME_UNSET) {
            PlayedRules.startPosition(first.positionMs, first.durationMs, first.playedAt != null)
        } else {
            startPositionMs
        }
        DebugLog.i(TAG, "${controller.packageName} plays \"${first.title}\"")
        MediaSession.MediaItemsWithStartPosition(resolved, 0, start)
    }

    /**
     * A media button or System UI's resume card with nothing loaded (#67): the last episode where it
     * was left, or Up Next's first after a finished one ([PlaybackResumption]). [isForPlayback] false only asks what would play, to show it.
     * Nothing to resume fails the future, which Media3 treats as the button doing nothing.
     */
    override fun onPlaybackResumption(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        isForPlayback: Boolean,
    ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = async {
        val resume = PlaybackResumption.of(
            container.episodes.lastOpened(),
            container.episodes.observeQueue().first(),
        ) { it.uri != null }
        val item = resume?.let { PlaybackItems.of(it.episode) }
        if (resume == null || item == null) {
            DebugLog.i(TAG, "Nothing to resume for ${controller.packageName}")
            throw UnsupportedOperationException("Nothing to resume")
        }
        if (isForPlayback) container.episodes.markOpened(resume.episode.id)
        DebugLog.i(
            TAG,
            "${controller.packageName} resumes \"${resume.episode.title}\" at ${resume.startMs} ms" +
                if (isForPlayback) "" else " (preview)",
        )
        MediaSession.MediaItemsWithStartPosition(listOf(item), 0, resume.startMs)
    }

    override fun onAddMediaItems(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        mediaItems: MutableList<MediaItem>,
    ): ListenableFuture<MutableList<MediaItem>> = async {
        mediaItems.mapNotNull { item ->
            item.takeIf { it.localConfiguration != null }
                ?: container.episodes.get(item.mediaId)?.let { PlaybackItems.of(it) }
        }.toMutableList()
    }

    override fun onSearch(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        query: String,
        params: LibraryParams?,
    ): ListenableFuture<LibraryResult<Void>> = async {
        session.notifySearchResultChanged(browser, query, LibraryTree.search(query, library()).size, params)
        LibraryResult.ofVoid()
    }

    override fun onGetSearchResult(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        query: String,
        page: Int,
        pageSize: Int,
        params: LibraryParams?,
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = async {
        val library = library()
        val titles = library.podcasts.associate { it.id to it.title }
        val items = LibraryTree.search(query, library).map { browsable(it, titles[it.podcastId], browser.packageName) }
        val from = (page * pageSize).coerceAtMost(items.size)
        LibraryResult.ofItemList(items.subList(from, (from + pageSize).coerceAtMost(items.size)), params)
    }

    private suspend fun library() = LibraryTree.Library(
        upNext = container.episodes.observeQueue().first(),
        downloads = container.episodes.listOnDevice(),
        recent = container.episodes.list().take(RECENT),
        podcasts = container.podcasts.observePodcasts().first().map {
            LibraryTree.PodcastFolder(it.podcast.id, it.podcast.title, it.podcast.artworkUrl)
        },
    )

    private fun folder(id: String, podcast: LibraryTree.PodcastFolder? = null, browser: String? = null): MediaItem {
        val title = podcast?.title ?: service.getString(
            when (id) {
                LibraryTree.UP_NEXT -> R.string.library_tab_up_next
                LibraryTree.DOWNLOADS -> R.string.player_browse_downloads
                LibraryTree.PODCASTS -> R.string.library_tab_podcasts
                LibraryTree.RECENT -> R.string.library_tab_recent
                else -> R.string.app_name
            },
        )
        return MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .setMediaType(
                        if (podcast !=
                            null
                        ) {
                            MediaMetadata.MEDIA_TYPE_PODCAST
                        } else {
                            MediaMetadata.MEDIA_TYPE_FOLDER_PODCASTS
                        },
                    )
                    .setArtworkUri(artwork(podcast?.artworkUrl, browser))
                    .build(),
            )
            .build()
    }

    /** A browsed episode: titles, duration, artwork and the played mark, but no URI. */
    private fun browsable(episode: Episode, podcastTitle: String?, browser: String): MediaItem = MediaItem.Builder()
        .setMediaId(episode.id)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(episode.title)
                .setArtist(podcastTitle)
                .setDurationMs(episode.durationMs.takeIf { it > 0 })
                .setArtworkUri(artwork(episode.artworkUrl, browser))
                .setIsBrowsable(false)
                .setIsPlayable(true)
                .setMediaType(MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE)
                .setExtras(
                    Bundle().apply {
                        putInt(
                            MediaConstants.EXTRAS_KEY_COMPLETION_STATUS,
                            completionStatus(LibraryTree.completion(episode)),
                        )
                    },
                )
                .build(),
        )
        .build()

    /** Artwork as a content URI granted to [browser] (Auto reads no web URLs), or none. */
    private fun artwork(url: String?, browser: String?) =
        if (url == null || browser == null) null else ArtworkProvider.forBrowser(service, url, browser)

    private fun completionStatus(completion: LibraryTree.Completion): Int = when (completion) {
        LibraryTree.Completion.NOT_PLAYED -> MediaConstants.EXTRAS_VALUE_COMPLETION_STATUS_NOT_PLAYED
        LibraryTree.Completion.PARTLY_PLAYED -> MediaConstants.EXTRAS_VALUE_COMPLETION_STATUS_PARTIALLY_PLAYED
        LibraryTree.Completion.PLAYED -> MediaConstants.EXTRAS_VALUE_COMPLETION_STATUS_FULLY_PLAYED
    }

    /** Runs [block] on the service's scope as the future Media3 waits for; a failure fails the future. */
    private fun <T> async(block: suspend () -> T): ListenableFuture<T> {
        val future = SettableFuture.create<T>()
        scope.launch {
            try {
                future.set(block())
            } catch (e: CancellationException) {
                future.cancel(false)
                throw e
            } catch (e: Exception) {
                DebugLog.w(TAG, "Library request failed", e)
                future.setException(e)
            }
        }
        return future
    }

    private companion object {
        const val TAG = "Playback"
        const val RECENT = 30
    }
}
