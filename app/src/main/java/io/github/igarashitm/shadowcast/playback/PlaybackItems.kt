package io.github.igarashitm.shadowcast.playback

import android.net.Uri
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import io.github.igarashitm.shadowcast.data.Episode

/** Media items for the playback service; the media id is the episode id, which the service saves by. */
object PlaybackItems {
    /** The notification loads artwork itself, outside our HTTP client, so upgrade http here too. */
    private fun artworkUri(url: String): Uri =
        url.replaceFirst(Regex("^http://", RegexOption.IGNORE_CASE), "https://").toUri()

    fun of(episode: Episode): MediaItem? {
        val uri = episode.uri ?: return null
        return MediaItem.Builder()
            .setMediaId(episode.id)
            .setUri(uri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(episode.title)
                    .setArtworkUri(episode.artworkUrl?.let { artworkUri(it) })
                    .build(),
            )
            .build()
    }
}
