package io.github.igarashitm.shadowcast.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.igarashitm.shadowcast.data.Episode
import io.github.igarashitm.shadowcast.data.db.PodcastWithCount

/**
 * Downloaded podcast files are often not labelled as audio: M4A/MP4 frequently shows up as
 * video/mp4 and some downloads are plain application/octet-stream. Accept those too; the
 * decoder simply uses the file's first audio track.
 */
private val PICKABLE_TYPES = arrayOf("audio/*", "video/*", "application/ogg", "application/octet-stream")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    episodes: List<Episode>,
    podcasts: List<PodcastWithCount>,
    refreshingPodcasts: Boolean,
    addPodcast: AddPodcastState,
    onOpenFile: (Uri) -> Unit,
    onOpenEpisode: (Episode) -> Unit,
    onDelete: (Episode) -> Unit,
    onOpenPodcast: (Long) -> Unit,
    onSubscribe: (String) -> Unit,
    onCancelAdd: () -> Unit,
    onRefreshPodcasts: () -> Unit,
    onShowSettings: () -> Unit,
    onShowDebug: () -> Unit,
) {
    val context = LocalContext.current
    var pendingDelete by remember { mutableStateOf<Episode?>(null) }
    var tab by rememberSaveable { mutableStateOf(LibraryTab.Podcasts) }
    var adding by rememberSaveable { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        // Keep read access across restarts so the episode can be reopened from the library.
        runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        onOpenFile(uri)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Shadowcast") },
                actions = {
                    TextButton(onClick = onShowSettings) { Text("Settings") }
                    TextButton(onClick = onShowDebug) { Text("Debug") }
                },
            )
        },
        floatingActionButton = {
            when (tab) {
                LibraryTab.Podcasts -> ExtendedFloatingActionButton(onClick = { adding = true }) { Text("Add podcast") }

                LibraryTab.Recent -> ExtendedFloatingActionButton(onClick = { picker.launch(PICKABLE_TYPES) }) {
                    Text("Open audio file")
                }
            }
        },
    ) { scaffoldPadding ->
        Column(Modifier.fillMaxSize().padding(scaffoldPadding)) {
            PrimaryTabRow(selectedTabIndex = tab.ordinal) {
                for (t in LibraryTab.entries) {
                    Tab(selected = tab == t, onClick = { tab = t }, text = { Text(t.label) })
                }
            }
            when (tab) {
                LibraryTab.Podcasts -> PodcastList(
                    podcasts,
                    refreshingPodcasts,
                    onRefreshPodcasts,
                    PaddingValues(),
                    onOpenPodcast,
                )

                LibraryTab.Recent -> RecentEpisodes(episodes, onOpenEpisode, onDelete = { pendingDelete = it })
            }
        }
    }

    if (adding) {
        AddPodcastDialog(
            state = addPodcast,
            onSubscribe = onSubscribe,
            onDismiss = {
                adding = false
                onCancelAdd()
            },
        )
    }

    pendingDelete?.let { episode ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Remove episode?") },
            text = {
                Text(
                    if (episode.podcastId == null) {
                        "\"${episode.title}\" and its transcript will be removed from Shadowcast. " +
                            "The audio file itself is not deleted."
                    } else {
                        "\"${episode.title}\" will be removed from Recent, with its position and transcript. " +
                            "It stays in its podcast."
                    },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onDelete(episode)
                    pendingDelete = null
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("Cancel") } },
        )
    }
}

private enum class LibraryTab(val label: String) {
    Podcasts("Podcasts"),
    Recent("Recent"),
}

@Composable
private fun RecentEpisodes(episodes: List<Episode>, onOpenEpisode: (Episode) -> Unit, onDelete: (Episode) -> Unit) {
    if (episodes.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
            Text(
                "Open a podcast episode (MP3, M4A, OGG…) to start.\n\n" +
                    "Shadowcast transcribes it on your device while you listen. " +
                    "Tap any word to jump there; long-press to look up a word or idiom.",
                style = MaterialTheme.typography.bodyLarge,
            )
        }
        return
    }
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(episodes, key = { it.id }) { episode ->
            EpisodeCard(episode, onClick = { onOpenEpisode(episode) }, onDelete = { onDelete(episode) })
        }
    }
}

@Composable
private fun EpisodeCard(episode: Episode, onClick: () -> Unit, onDelete: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp, end = 4.dp)) {
            Text(
                episode.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(end = 12.dp),
            )
            if (episode.durationMs > 0) {
                LinearProgressIndicator(
                    progress = { (episode.positionMs.toFloat() / episode.durationMs).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp, end = 12.dp),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                val position = if (episode.durationMs > 0) {
                    "${formatTime(episode.positionMs)} / ${formatTime(episode.durationMs)}"
                } else {
                    formatTime(episode.positionMs)
                }
                val played = if (episode.playedAt != null) "Played · " else ""
                val transcript = when {
                    episode.transcriptComplete -> "Transcript ready"

                    episode.durationMs > 0 && episode.transcribedMs > 0 ->
                        "Transcript ${(100 * episode.transcribedMs / episode.durationMs).coerceIn(0, 99)}%"

                    else -> "Not transcribed yet"
                }
                Text(
                    "$played$position · $transcript",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onDelete) { Text("Remove") }
            }
        }
    }
}

internal fun formatTime(ms: Long): String {
    val totalSeconds = ms / 1000
    val h = totalSeconds / 3600
    val m = (totalSeconds % 3600) / 60
    val s = totalSeconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
