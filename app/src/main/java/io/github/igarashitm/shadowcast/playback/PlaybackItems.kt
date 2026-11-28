package io.github.igarashitm.shadowcast.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import io.github.igarashitm.shadowcast.data.Episode

/** Media items for the playback service; the media id is the episode id, which the service saves by. */
object PlaybackItems {
    fun of(episode: Episode): MediaItem? {
        val uri = episode.uri ?: return null
        return MediaItem.Builder()
            .setMediaId(episode.id)
            .setUri(uri)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(episode.title).build())
            .build()
    }
}
