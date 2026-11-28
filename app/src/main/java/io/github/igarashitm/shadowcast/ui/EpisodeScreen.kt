package io.github.igarashitm.shadowcast.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
    val notes = remember(episode.description) { ShowNotes.parse(episode.description) }
    val playable = episode.uri != null
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(podcastTitle, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { TextButton(onClick = onBack) { Text("‹ Episodes") } },
            )
        },
    ) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            item(key = "header") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Artwork(episode.artworkUrl, 96.dp, Modifier.padding(end = 16.dp))
                    Column {
                        Text(episode.title, style = MaterialTheme.typography.titleMedium)
                        val details = listOfNotNull(
                            episode.publishedAt?.let(::formatDate),
                            episode.durationMs.takeIf { it > 0 }?.let(::formatTime),
                            if (episode.progress == EpisodeProgress.Played) "Played" else null,
                            downloadLabel(episode).takeIf { !playable },
                        )
                        Text(
                            details.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            item(key = "actions") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val downloading = episode.download == DownloadState.Queued ||
                        episode.download == DownloadState.Downloading
                    when {
                        playable -> Button(onClick = onPlay) {
                            Text(if (episode.progress == EpisodeProgress.InProgress) "Resume" else "Play")
                        }

                        downloading -> OutlinedButton(onClick = onCancelDownload) { Text("Cancel download") }

                        episode.audioUrl != null -> Button(onClick = onDownload) { Text("Download") }
                    }
                    val queued = episode.queuePosition != null
                    if (queued || episode.audioUrl != null) {
                        OutlinedButton(onClick = { onSetQueued(!queued) }) {
                            Text(if (queued) "Remove from Up Next" else "Add to Up Next")
                        }
                    }
                }
            }
            when (chapters) {
                is ChaptersState.Loaded -> if (chapters.chapters.isNotEmpty()) {
                    item(key = "chapters-title") { SectionHeading("Chapters") }
                    items(chapters.chapters, key = { "chapter-${it.startMs}-${it.title}" }) { chapter ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable(enabled = playable) { onPlayFrom(chapter.startMs) }
                                .padding(vertical = 6.dp),
                        ) {
                            Text(
                                formatTime(chapter.startMs),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(end = 12.dp),
                            )
                            Text(chapter.title, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    if (!playable) {
                        item(key = "chapters-hint") {
                            Text(
                                "Download the episode to play from a chapter.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                ChaptersState.Loading -> item(key = "chapters-loading") {
                    Text(
                        "Loading chapters…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                ChaptersState.Failed, null -> Unit
            }
            if (notes.isNotEmpty()) {
                item(key = "notes-title") {
                    HorizontalDivider()
                    SectionHeading("Show notes")
                }
                item(key = "notes") { ShowNotesText(notes) }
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
