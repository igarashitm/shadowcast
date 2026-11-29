package io.github.igarashitm.shadowcast.playback

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import io.github.igarashitm.shadowcast.data.Episode
import io.github.igarashitm.shadowcast.data.EpisodeStore
import io.github.igarashitm.shadowcast.data.sourceFacts
import io.github.igarashitm.shadowcast.debug.DebugLog
import io.github.igarashitm.shadowcast.transcript.AlignmentCodec
import io.github.igarashitm.shadowcast.transcript.AudioFileKey
import io.github.igarashitm.shadowcast.transcript.PhraseSourcing
import io.github.igarashitm.shadowcast.transcript.PlayingPhrases
import io.github.igarashitm.shadowcast.transcript.PublisherTranscript
import io.github.igarashitm.shadowcast.transcript.TranscriptSource
import io.github.igarashitm.shadowcast.transcript.TranscriptSources
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

/**
 * The playback service's own view of the playing episode's phrases (#66, #48): when the item
 * changes, it follows that episode in the store and reads its transcript the way the player
 * would ([PhraseSourcing.fromStore]), again whenever transcription saves more or a sync is stored,
 * into [NowPlaying.stored]. So hands-free shadowing and the phrase buttons work without the player
 * screen, through Up Next or from Android Auto.
 */
class StoredPhrases(
    private val context: Context,
    private val store: EpisodeStore,
    private val nowPlaying: NowPlaying,
    private val scope: CoroutineScope,
) : Player.Listener {
    private var watching: Job? = null
    private var fileKey: Pair<String, String?>? = null

    fun watch(episodeId: String?) {
        watching?.cancel()
        nowPlaying.stored.value = null
        val id = episodeId?.ifEmpty { null } ?: return
        watching = scope.launch {
            store.observe(id).filterNotNull().distinctUntilChanged { a, b ->
                relevant(a) == relevant(b)
            }.collectLatest { episode ->
                delay(SETTLE_MS)
                try {
                    nowPlaying.stored.value = load(episode)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    DebugLog.w(TAG, "Couldn't read the phrases of \"${episode.title}\"", e)
                }
            }
        }
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = watch(mediaItem?.mediaId)

    private fun relevant(e: Episode) = listOf(
        e.transcribedMs,
        e.transcriptComplete,
        e.publisherEngine,
        e.alignment,
        e.transcriptSource,
        e.uri,
        e.publisherRetryAt,
    )

    private suspend fun load(episode: Episode): PlayingPhrases {
        val show = TranscriptSources.decide(episode.sourceFacts(), System.currentTimeMillis()).show
        val publisher = if (show ==
            TranscriptSource.PUBLISHER
        ) {
            store.loadTranscript(episode.id, TranscriptSource.PUBLISHER)
        } else {
            emptyList()
        }
        val alignment = AlignmentCodec.decode(episode.alignment)
        val needsKey =
            show == TranscriptSource.PUBLISHER && PublisherTranscript.isTimedByPublisher(episode.publisherEngine) &&
                alignment != null
        return PhraseSourcing.fromStore(
            episode.id,
            show,
            episode.publisherEngine,
            publisher,
            store.loadTranscript(episode.id),
            alignment,
            if (needsKey) keyOf(episode) else null,
            episode.durationMs,
        )
    }

    /** The audio file's key for a saved sync, hashed once per file (it reads the first megabyte). */
    private suspend fun keyOf(episode: Episode): String? {
        val uri = episode.uri ?: return null
        fileKey?.takeIf { it.first == uri.toString() }?.let { return it.second }
        return AudioFileKey.of(context, uri).also { fileKey = uri.toString() to it }
    }

    private companion object {
        const val TAG = "Playback"

        /** Transcription saves a phrase and its progress in quick succession; read once they've settled. */
        const val SETTLE_MS = 500L
    }
}
