package io.github.igarashitm.shadowcast.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.igarashitm.shadowcast.R
import io.github.igarashitm.shadowcast.data.Episode
import io.github.igarashitm.shadowcast.data.EpisodeProgress
import io.github.igarashitm.shadowcast.data.db.DownloadState
import io.github.igarashitm.shadowcast.data.progress
import io.github.igarashitm.shadowcast.feed.ShowNotes

/** An episode's page: what it is, its chapters and its show notes, with play and download actions. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EpisodeScreen(
    episode: Episode,
    podcastTitle: String,
    chapters: ChaptersState?,
    onBack: () -> Unit,
    onPlay: () -> Unit,
    onPlayFrom: (Long) -> Unit,
    onDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onSetQueued: (Boolean) -> Unit,
) {
    val playable = episode.uri != null
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets(0),
                title = { Text(podcastTitle, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    TextButton(onClick = onBack) { Text(stringResource(R.string.library_back_to_episodes)) }
                },
            )
        },
    ) { padding ->
        EpisodeDetails(
            episode = episode,
            podcastTitle = null,
            chapters = chapters,
            onChapter = onPlayFrom.takeIf { playable },
            modifier = Modifier.fillMaxSize().padding(padding),
            actions = {
                EpisodeActions(episode, onPlay, onDownload, onCancelDownload, onSetQueued)
            },
        )
    }
}

/**
 * An episode's details, shared by its page and the player's Details page: title, date, length,
 * played and download state, then [actions] if any, its chapters and its show notes.
 * [onChapter] jumps to a chapter; null when the audio isn't on the device yet, which the list says.
 * [podcastTitle] is shown above the episode's title where no bar names the podcast.
 */
@Composable
fun EpisodeDetails(
    episode: Episode,
    podcastTitle: String?,
    chapters: ChaptersState?,
    onChapter: ((Long) -> Unit)?,
    modifier: Modifier = Modifier,
    actions: (@Composable () -> Unit)? = null,
) {
    val notes = remember(episode.description) { ShowNotes.parse(episode.description) }
    val playable = episode.uri != null
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier,
    ) {
        item(key = "header") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Artwork(episode.artworkUrl, 96.dp, Modifier.padding(end = 16.dp))
                Column {
                    podcastTitle?.let {
                        Text(it, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    }
                    Text(episode.title, style = MaterialTheme.typography.titleMedium)
                    val details = listOfNotNull(
                        episode.publishedAt?.let { Formats.dateTime(it) },
                        episode.durationMs.takeIf { it > 0 }?.let(::formatTime),
                        stringResource(R.string.library_played).takeIf {
                            episode.progress == EpisodeProgress.Played
                        },
                        downloadLabel(episode).takeIf { !playable },
                    )
                    Text(
                        details.joinToString(stringResource(R.string.common_separator)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (actions != null) item(key = "actions") { actions() }
        when (chapters) {
            is ChaptersState.Loaded -> if (chapters.chapters.isNotEmpty()) {
                item(key = "chapters-title") { SectionHeading(stringResource(R.string.library_chapters)) }
                items(chapters.chapters, key = { "chapter-${it.startMs}-${it.title}" }) { chapter ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable(enabled = onChapter != null) { onChapter?.invoke(chapter.startMs) }
                            .padding(vertical = 6.dp),
                    ) {
                        Text(
                            formatTime(chapter.startMs),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(end = 12.dp),
                        )
                        Text(
                            chapter.title ?: stringResource(R.string.library_untitled_chapter),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                if (onChapter == null) {
                    item(key = "chapters-hint") {
                        Text(
                            stringResource(R.string.library_chapters_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            ChaptersState.Loading -> item(key = "chapters-loading") {
                Text(
                    stringResource(R.string.library_chapters_loading),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            ChaptersState.Failed, null -> Unit
        }
        if (notes.isNotEmpty()) {
            item(key = "notes-title") {
                HorizontalDivider()
                SectionHeading(stringResource(R.string.library_show_notes))
            }
            item(key = "notes") { ShowNotesText(notes) }
        }
    }
}

/** The episode page's play or download button and its Up Next toggle. */
@Composable
private fun EpisodeActions(
    episode: Episode,
    onPlay: () -> Unit,
    onDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onSetQueued: (Boolean) -> Unit,
) {
    val playable = episode.uri != null
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val downloading = episode.download == DownloadState.Queued ||
            episode.download == DownloadState.Downloading
        when {
            playable -> Button(onClick = onPlay) {
                Text(
                    stringResource(
                        if (episode.progress == EpisodeProgress.InProgress) {
                            R.string.library_resume
                        } else {
                            R.string.common_play
                        },
                    ),
                )
            }

            downloading -> OutlinedButton(onClick = onCancelDownload) {
                Text(stringResource(R.string.library_cancel_download))
            }

            episode.audioUrl != null -> Button(onClick = onDownload) {
                Text(stringResource(R.string.common_download))
            }
        }
        val queued = episode.queuePosition != null
        if (queued || episode.audioUrl != null) {
            OutlinedButton(onClick = { onSetQueued(!queued) }) {
                Text(
                    stringResource(
                        if (queued) {
                            R.string.library_remove_from_up_next
                        } else {
                            R.string.library_add_to_up_next
                        },
                    ),
                )
            }
        }
    }
}

@Composable
internal fun SectionHeading(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 8.dp),
    )
}
