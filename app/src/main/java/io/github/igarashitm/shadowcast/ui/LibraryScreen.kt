package io.github.igarashitm.shadowcast.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.igarashitm.shadowcast.R
import io.github.igarashitm.shadowcast.data.Episode
import io.github.igarashitm.shadowcast.data.LibraryPage
import io.github.igarashitm.shadowcast.data.PodcastSort
import io.github.igarashitm.shadowcast.data.db.PodcastWithCount
import io.github.igarashitm.shadowcast.data.sourceFacts
import io.github.igarashitm.shadowcast.feed.ShowFilters

/**
 * Downloaded podcast files are often not labelled as audio: M4A/MP4 frequently shows up as
 * video/mp4 and some downloads are plain application/octet-stream. Accept those too; the
 * decoder simply uses the file's first audio track.
 */

private val PICKABLE_TYPES = arrayOf("audio/*", "video/*", "application/ogg", "application/octet-stream")

/** OPML exports come with all kinds of MIME types (or none), so any file can be picked; the parser checks it. */
private val OPML_TYPES = arrayOf("*/*")

/**
 * The library: Podcasts, Up Next and Recent tabs. [onShowDebug] is null while the debug menu is off. [podcastDetail], a podcast's page or one of its
 * episodes' pages, shows as the Podcasts tab's content, so the tabs stay at hand and switching away
 * and back keeps it open.
 */
@Composable
fun LibraryScreen(
    tab: LibraryTab,
    onTabChange: (LibraryTab) -> Unit,
    podcastDetail: (@Composable () -> Unit)?,
    episodes: List<Episode>,
    queue: List<Episode>,
    transcribingAhead: String?,
    podcasts: List<PodcastWithCount>,
    library: LibraryPage,
    onLibraryFilters: (ShowFilters) -> Unit,
    onLibrarySort: (PodcastSort) -> Unit,
    refreshingPodcasts: Boolean,
    addPodcast: AddPodcastState?,
    import: ImportState,
    onOpenFile: (Uri) -> Unit,
    onOpenEpisode: (Episode) -> Unit,
    onDelete: (Episode) -> Unit,
    onOpenPodcast: (Long) -> Unit,
    onSubscribe: (String) -> Unit,
    onStartAdd: () -> Unit,
    onSearchInput: (String) -> Unit,
    onSearch: (String) -> Unit,
    onSearchFilters: (ShowFilters) -> Unit,
    onCancelAdd: () -> Unit,
    preview: PreviewActions,
    onRefreshPodcasts: () -> Unit,
    onShowSettings: () -> Unit,
    onShowDebug: (() -> Unit)?,
    onDequeue: (Episode) -> Unit,
    onMoveInQueue: (Episode, Int) -> Unit,
    onPlayNext: (Episode) -> Unit,
    onPlayLast: (Episode) -> Unit,
    onImportOpml: (Uri) -> Unit,
    onFinishImport: (Boolean) -> Unit,
    /** Sync lost access to its file (#70): a banner says so, with Choose again. */
    syncLostAccess: Boolean = false,
    onUseSyncFile: (Uri) -> Unit = {},
) {
    val context = LocalContext.current
    var pendingDelete by remember { mutableStateOf<Episode?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        // Keep read access across restarts so the episode can be reopened from the library.
        runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        onOpenFile(uri)
    }

    Scaffold(
        floatingActionButton = {
            when (tab) {
                LibraryTab.Podcasts -> if (podcastDetail == null) {
                    ExtendedFloatingActionButton(onClick = onStartAdd) {
                        Text(stringResource(R.string.library_add_podcast))
                    }
                }

                LibraryTab.Recent -> ExtendedFloatingActionButton(onClick = { picker.launch(PICKABLE_TYPES) }) {
                    Text(stringResource(R.string.library_open_audio_file))
                }

                LibraryTab.UpNext -> Unit
            }
        },
    ) { scaffoldPadding ->
        Column(Modifier.fillMaxSize().padding(scaffoldPadding).consumeWindowInsets(scaffoldPadding)) {
            LibraryTabs(tab, onTabChange, onShowSettings, onShowDebug)
            if (syncLostAccess) SyncLostAccessBanner(onUseSyncFile)
            when (tab) {
                LibraryTab.Podcasts -> if (podcastDetail != null) {
                    podcastDetail()
                } else {
                    PodcastList(
                        library,
                        refreshingPodcasts,
                        onRefreshPodcasts,
                        PaddingValues(),
                        onOpenPodcast,
                        onLibraryFilters,
                        onLibrarySort,
                    )
                }

                LibraryTab.UpNext -> UpNext(
                    UpNextActions(onOpenEpisode, onDequeue, onMoveInQueue, onPlayNext, onPlayLast),
                    queue,
                    transcribingAhead,
                )

                LibraryTab.Recent -> RecentEpisodes(episodes, onOpenEpisode, onDelete = { pendingDelete = it })
            }
        }
    }

    val opmlPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        onCancelAdd()
        onImportOpml(uri)
    }

    ImportDialog(import, onFinishImport)

    if (addPodcast != null) {
        AddPodcastDialog(
            state = addPodcast,
            subscribedFeeds = podcasts.map { it.podcast.feedUrl }.toSet(),
            onSubscribe = onSubscribe,
            onInput = onSearchInput,
            onSearch = onSearch,
            onSearchFilters = onSearchFilters,
            onImportOpml = { opmlPicker.launch(OPML_TYPES) },
            onDismiss = onCancelAdd,
            preview = preview,
        )
    }

    pendingDelete?.let { episode ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.library_remove_episode_title)) },
            text = {
                Text(
                    stringResource(
                        if (episode.podcastId == null) {
                            R.string.library_remove_file_text
                        } else {
                            R.string.library_remove_recent_text
                        },
                        episode.title,
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onDelete(episode)
                    pendingDelete = null
                }) { Text(stringResource(R.string.common_remove)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text(stringResource(R.string.common_cancel)) }
            },
        )
    }
}

/**
 * The tabs with Settings and Debug on the same line, where an app bar used to be. The tabs are only
 * as wide as their labels and scroll when a narrow window can't fit them, so a label (Japanese
 * ones are wider) is never cut off by the icons.
 */
@Composable
private fun LibraryTabs(
    tab: LibraryTab,
    onTabChange: (LibraryTab) -> Unit,
    onShowSettings: () -> Unit,
    onShowDebug: (() -> Unit)?,
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PrimaryScrollableTabRow(
                selectedTabIndex = tab.ordinal,
                modifier = Modifier.weight(1f),
                edgePadding = 0.dp,
                minTabWidth = 0.dp,
                divider = {},
            ) {
                for (t in LibraryTab.entries) {
                    Tab(selected = tab == t, onClick = { onTabChange(t) }) {
                        Text(
                            stringResource(t.label),
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
                        )
                    }
                }
            }
            IconButton(onClick = onShowSettings) {
                Icon(painterResource(R.drawable.ic_settings), stringResource(R.string.library_settings))
            }
            if (onShowDebug != null) {
                IconButton(onClick = onShowDebug) {
                    Icon(painterResource(R.drawable.ic_bug_report), stringResource(R.string.library_debug))
                }
            }
        }
        HorizontalDivider()
    }
}

enum class LibraryTab(@param:StringRes val label: Int) {
    Podcasts(R.string.library_tab_podcasts),
    UpNext(R.string.library_tab_up_next),
    Recent(R.string.library_tab_recent),
}

/** What the Up Next list can do with an episode. */
internal class UpNextActions(
    val open: (Episode) -> Unit,
    val remove: (Episode) -> Unit,
    val move: (Episode, Int) -> Unit,
    val playNext: (Episode) -> Unit,
    val playLast: (Episode) -> Unit,
)

/**
 * The queue in play order. Drag an episode by its handle to reorder; the list reorders locally
 * while dragging and the new position is saved on release.
 */
@Composable
internal fun UpNext(actions: UpNextActions, queue: List<Episode>, transcribingAhead: String?) {
    if (queue.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
            Text(
                stringResource(R.string.library_up_next_empty),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
        return
    }
    val listState = rememberLazyListState()
    var order by remember { mutableStateOf(queue) }
    var dragging by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val shown = if (dragging == null) queue else order

    fun dragBy(dy: Float) {
        dragOffset += dy
        val visible = listState.layoutInfo.visibleItemsInfo
        val current = visible.firstOrNull { it.key == dragging } ?: return
        val center = current.offset + dragOffset + current.size / 2f
        val target = visible.firstOrNull { it.key != dragging && center >= it.offset && center <= it.offset + it.size }
            ?: return
        val from = order.indexOfFirst { it.id == dragging }
        val to = order.indexOfFirst { it.id == target.key }
        if (from < 0 || to < 0) return
        order = order.toMutableList().apply { add(to, removeAt(from)) }
        dragOffset += current.offset - target.offset
    }

    fun endDrag() {
        val id = dragging ?: return
        val episode = queue.firstOrNull { it.id == id }
        val newIndex = order.indexOfFirst { it.id == id }
        dragging = null
        dragOffset = 0f
        if (episode != null && newIndex >= 0 && newIndex != queue.indexOf(episode)) actions.move(episode, newIndex)
    }

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(shown, key = { it.id }) { episode ->
            val isDragged = dragging == episode.id
            val ready = episode.uri != null
            var menuOpen by remember { mutableStateOf(false) }
            val dragLabel = stringResource(R.string.library_drag_to_reorder)
            Card(
                Modifier
                    .fillMaxWidth()
                    .zIndex(if (isDragged) 1f else 0f)
                    .graphicsLayer { translationY = if (isDragged) dragOffset else 0f }
                    .clickable(enabled = ready && dragging == null) { actions.open(episode) },
                elevation = CardDefaults.cardElevation(defaultElevation = if (isDragged) 8.dp else 1.dp),
            ) {
                Row(Modifier.padding(top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "≡",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .semantics { contentDescription = dragLabel }
                            .pointerInput(episode.id) {
                                detectDragGestures(
                                    onDragStart = {
                                        order = queue
                                        dragging = episode.id
                                        dragOffset = 0f
                                    },
                                    onDragEnd = ::endDrag,
                                    onDragCancel = ::endDrag,
                                ) { change, amount ->
                                    change.consume()
                                    dragBy(amount.y)
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                    Artwork(episode.artworkUrl, ListArtworkSize, Modifier.padding(end = 12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            episode.title,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val left = (episode.durationMs - episode.positionMs).takeIf { episode.durationMs > 0 && it > 0 }
                        val time = when {
                            !ready -> stringResource(R.string.library_waiting_for_download)

                            episode.positionMs > 0 && left != null ->
                                stringResource(R.string.library_time_left, formatTime(left))

                            episode.durationMs > 0 -> formatTime(episode.durationMs)

                            else -> ""
                        }
                        Text(
                            listOfNotNull(
                                time.ifEmpty { null },
                                transcriptNote(episode, transcribingAhead),
                                publishedDate(episode.publishedAt),
                            ).joinToString(stringResource(R.string.common_separator)),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Box {
                        TextButton(onClick = { menuOpen = true }) { Text("⋮") }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.library_play_next)) }, onClick = {
                                menuOpen = false
                                actions.playNext(episode)
                            })
                            DropdownMenuItem(text = { Text(stringResource(R.string.library_move_to_end)) }, onClick = {
                                menuOpen = false
                                actions.playLast(episode)
                            })
                            DropdownMenuItem(text = {
                                Text(stringResource(R.string.library_remove_from_up_next))
                            }, onClick = {
                                menuOpen = false
                                actions.remove(episode)
                            })
                        }
                    }
                }
            }
        }
    }
}

/** How far the episode's transcript is, for the Up Next list. */
@Composable
private fun transcriptNote(episode: Episode, transcribingAhead: String?): String? = when {
    episode.transcriptComplete -> stringResource(R.string.library_transcript_ready)

    episode.sourceFacts().publisherSuffices -> stringResource(R.string.library_publisher_transcript)

    episode.id == transcribingAhead -> if (episode.durationMs > 0) {
        stringResource(
            R.string.library_transcribing_percent,
            (episode.transcribedMs * 100 / episode.durationMs).coerceIn(0, 99).toInt(),
        )
    } else {
        stringResource(R.string.library_transcribing)
    }

    episode.transcribedMs > 0 -> stringResource(R.string.library_transcribed_to, formatTime(episode.transcribedMs))

    else -> null
}

@Composable
internal fun RecentEpisodes(episodes: List<Episode>, onOpenEpisode: (Episode) -> Unit, onDelete: (Episode) -> Unit) {
    if (episodes.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
            Text(
                stringResource(R.string.library_recent_empty),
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
        Row {
            Artwork(episode.artworkUrl, ListArtworkSize, Modifier.padding(start = 12.dp, top = 12.dp))
            EpisodeCardDetails(episode, onDelete)
        }
    }
}

@Composable
private fun EpisodeCardDetails(episode: Episode, onDelete: () -> Unit) {
    Column(Modifier.padding(start = 12.dp, top = 12.dp, bottom = 4.dp, end = 4.dp)) {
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
            val played = if (episode.playedAt != null) stringResource(R.string.library_played) else null
            val transcript = when {
                episode.transcriptComplete -> stringResource(R.string.library_transcript_ready)

                episode.durationMs > 0 && episode.transcribedMs > 0 -> stringResource(
                    R.string.library_transcript_percent,
                    (100 * episode.transcribedMs / episode.durationMs).coerceIn(0, 99).toInt(),
                )

                else -> stringResource(R.string.library_not_transcribed)
            }
            Text(
                listOfNotNull(played, position, transcript, publishedDate(episode.publishedAt))
                    .joinToString(stringResource(R.string.common_separator)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onDelete) { Text(stringResource(R.string.common_remove)) }
        }
    }
}

internal fun formatTime(ms: Long): String = Formats.clock(ms)
