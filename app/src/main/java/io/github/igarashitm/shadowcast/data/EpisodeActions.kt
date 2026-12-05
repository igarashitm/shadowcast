package io.github.igarashitm.shadowcast.data

import io.github.igarashitm.shadowcast.data.db.DownloadState

/**
 * What a podcast page's episode row offers: what tapping it does, which download action its menu
 * has, and whether it can join Up Next or play next. An episode without audio (a feed item with no
 * enclosure) can only be shown and marked.
 */
data class EpisodeActions(
    val tap: Tap,
    val download: Download?,
    /** Whether the menu offers adding to or removing from Up Next; [queued] says which. */
    val queueable: Boolean,
    val queued: Boolean,
    val playNext: Boolean,
) {
    enum class Tap { Open, Download, Nothing }

    enum class Download { Delete, Cancel, Start }

    companion object {
        /** [episode]'s actions; [downloaded] is whether its audio is on the device. */
        fun of(episode: Episode, downloaded: Boolean = episode.uri != null): EpisodeActions {
            val hasAudio = episode.audioUrl != null
            val downloading = episode.download == DownloadState.Queued || episode.download == DownloadState.Downloading
            val unplayed = episode.progress != EpisodeProgress.Played
            val queued = episode.queuePosition != null
            return EpisodeActions(
                tap = when {
                    downloaded -> Tap.Open
                    hasAudio && !downloading -> Tap.Download
                    else -> Tap.Nothing
                },
                download = when {
                    downloaded -> Download.Delete
                    downloading -> Download.Cancel
                    hasAudio -> Download.Start
                    else -> null
                },
                queueable = queued || (unplayed && hasAudio),
                queued = queued,
                playNext = unplayed && hasAudio,
            )
        }
    }
}
