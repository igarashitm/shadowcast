package io.github.igarashitm.shadowcast.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.igarashitm.shadowcast.data.Episode
import io.github.igarashitm.shadowcast.data.EpisodeProgress
import io.github.igarashitm.shadowcast.data.LibraryPage
import io.github.igarashitm.shadowcast.data.QueueMode
import io.github.igarashitm.shadowcast.data.db.DownloadState
import io.github.igarashitm.shadowcast.data.db.PodcastWithCount
import io.github.igarashitm.shadowcast.data.progress
import io.github.igarashitm.shadowcast.feed.FeedText
import io.github.igarashitm.shadowcast.feed.FeedUrls
import io.github.igarashitm.shadowcast.feed.PodcastSearch
import io.github.igarashitm.shadowcast.feed.SearchPage
import io.github.igarashitm.shadowcast.feed.ShowFilters
import io.github.igarashitm.shadowcast.feed.ShowNotes
import io.github.igarashitm.shadowcast.language.Languages
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** The subscriptions list shown in the library's Podcasts tab; pull down to check all feeds. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PodcastList(
    library: LibraryPage,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    contentPadding: PaddingValues,
    onOpen: (Long) -> Unit,
    onFilters: (ShowFilters) -> Unit,
) {
    PullToRefreshBox(isRefreshing = refreshing, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
        Column {
            if (library.podcasts.size > 1) {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    ShowFilterChips(
                        library.filters,
                        library.languageChoices,
                        library.categories,
                        onFilters,
                        transcriptsToggle = library.anyTranscripts || library.filters.hasTranscripts,
                    )
                }
            }
            if (library.hiddenByFilters) {
                FilteredOut(
                    library.podcasts.size,
                    library.filters,
                    onClear = { onFilters(ShowFilters()) },
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            } else {
                PodcastListContent(library.shown, contentPadding, onOpen)
            }
        }
    }
}

@Composable
private fun PodcastListContent(
    podcasts: List<PodcastWithCount>,
    contentPadding: PaddingValues,
    onOpen: (Long) -> Unit,
) {
    if (podcasts.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(contentPadding).padding(32.dp), contentAlignment = Alignment.Center) {
            Text(
                "Add a podcast by pasting its RSS feed address.\n\n" +
                    "Most podcast websites link to it as \"RSS\"; Apple Podcasts and Spotify pages don't show it.",
                style = MaterialTheme.typography.bodyLarge,
            )
        }
        return
    }
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize().padding(contentPadding),
    ) {
        items(podcasts, key = { it.podcast.id }) { item ->
            Card(Modifier.fillMaxWidth().clickable { onOpen(item.podcast.id) }) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Artwork(item.podcast.artworkUrl, 56.dp, Modifier.padding(end = 12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            item.podcast.title,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val author = item.podcast.author?.let { "$it · " }.orEmpty()
                        val unplayed = if (item.unplayedCount > 0) " · ${item.unplayedCount} unplayed" else ""
                        val failed = if (item.podcast.lastRefreshError != null) " · last refresh failed" else ""
                        Text(
                            "$author${item.episodeCount} episodes$unplayed$failed",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun AddPodcastDialog(
    state: AddPodcastState,
    subscribedFeeds: Set<String>,
    onSubscribe: (String) -> Unit,
    onSearch: (String) -> Unit,
    onSearchFilters: (ShowFilters) -> Unit,
    onImportOpml: () -> Unit,
    onDismiss: () -> Unit,
) {
    var input by rememberSaveable { mutableStateOf("") }
    val busy = state == AddPodcastState.Working || state == AddPodcastState.Searching
    val isAddress = PodcastSearch.isAddress(input)
    val submit = { if (input.isNotBlank()) (if (isAddress) onSubscribe(input) else onSearch(input)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add podcast") },
        text = {
            Column {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text("Search by name, or paste a feed address") },
                    placeholder = { Text("Around the House") },
                    singleLine = true,
                    enabled = !busy,
                    keyboardOptions = KeyboardOptions(imeAction = if (isAddress) ImeAction.Go else ImeAction.Search),
                    keyboardActions = KeyboardActions(onGo = { submit() }, onSearch = { submit() }),
                    modifier = Modifier.fillMaxWidth(),
                )
                when (state) {
                    AddPodcastState.Working, AddPodcastState.Searching ->
                        LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 12.dp))

                    is AddPodcastState.Failed -> Text(
                        state.message,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 12.dp),
                    )

                    is AddPodcastState.Results ->
                        SearchResults(state.page, subscribedFeeds, onSubscribe, onSearchFilters)

                    AddPodcastState.Idle -> Unit
                }
                if (state !is AddPodcastState.Results) {
                    TextButton(onClick = onImportOpml, enabled = !busy, modifier = Modifier.padding(top = 8.dp)) {
                        Text("Import OPML file from another app…")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = submit, enabled = !busy && input.isNotBlank()) {
                Text(if (isAddress) "Subscribe" else "Search")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun SearchResults(
    page: SearchPage,
    subscribedFeeds: Set<String>,
    onSubscribe: (String) -> Unit,
    onFilters: (ShowFilters) -> Unit,
) {
    if (page.results.isEmpty()) {
        Text(
            "No podcasts found for “${page.query}”. Try other words, or paste the feed address.",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(top = 12.dp),
        )
        return
    }
    ShowFilterChips(
        page.filters,
        page.languageChoices,
        page.categories,
        onFilters,
        detecting = page.detecting,
        searchToggles = true,
    )
    if (page.hiddenByFilters) {
        FilteredOut(page.results.size, page.filters, onClear = { onFilters(ShowFilters()) })
        return
    }
    LazyColumn(Modifier.padding(top = 8.dp).heightIn(max = 360.dp)) {
        items(page.shown, key = { it.feedUrl }) { result ->
            val subscribed = FeedUrls.normalize(result.feedUrl) in subscribedFeeds
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(enabled = !subscribed) { onSubscribe(result.feedUrl) }
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Artwork(result.artworkUrl, ListArtworkSize, Modifier.padding(end = 12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        result.title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val details = listOfNotNull(
                        result.author,
                        result.genres.firstOrNull(),
                        result.episodeCount?.let { "$it episodes" },
                        "Explicit".takeIf { result.explicit },
                        if (subscribed) "Subscribed" else null,
                    )
                    Text(
                        details.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * Filter chips for a list of shows, shared by search and the library: languages (with All),
 * then the toggles that apply to the list, then [categories]. Each change replaces [filters].
 */
@Composable
private fun ShowFilterChips(
    filters: ShowFilters,
    languages: List<String>,
    categories: List<String>,
    onFilters: (ShowFilters) -> Unit,
    detecting: Boolean = false,
    searchToggles: Boolean = false,
    transcriptsToggle: Boolean = false,
) {
    Row(
        Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for (language in languages) {
            FilterChip(
                selected = filters.language == language,
                onClick = { onFilters(filters.copy(language = language)) },
                label = { Text(ShowFilters.languageName(language)) },
            )
        }
        FilterChip(
            selected = filters.language == null,
            onClick = { onFilters(filters.copy(language = null)) },
            label = { Text(if (detecting) "All (detecting…)" else "All") },
        )
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (transcriptsToggle) {
            FilterChip(
                selected = filters.hasTranscripts,
                onClick = { onFilters(filters.copy(hasTranscripts = !filters.hasTranscripts)) },
                label = { Text("Has transcripts") },
            )
        }
        if (searchToggles) {
            FilterChip(
                selected = filters.activeOnly,
                onClick = { onFilters(filters.copy(activeOnly = !filters.activeOnly)) },
                label = { Text("Active") },
            )
            FilterChip(
                selected = filters.hideExplicit,
                onClick = { onFilters(filters.copy(hideExplicit = !filters.hideExplicit)) },
                label = { Text("Hide explicit") },
            )
        }
        for (category in categories) {
            FilterChip(
                selected = filters.category == category,
                onClick = { onFilters(filters.copy(category = category.takeIf { filters.category != it })) },
                label = { Text(category) },
            )
        }
    }
}

/** What to say when filters hide every show in a list of [total]. */
@Composable
private fun FilteredOut(total: Int, filters: ShowFilters, onClear: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(
            "None of the $total ${if (total == 1) "podcast matches" else "podcasts match"}: " +
                "${filters.describe(ShowFilters::languageName)}.",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(top = 12.dp),
        )
        TextButton(onClick = onClear) { Text("Clear filters") }
    }
}

/** Progress and outcome of an OPML import. */
@Composable
fun ImportDialog(state: ImportState, onFinish: (markOlderPlayed: Boolean) -> Unit) {
    when (state) {
        ImportState.Idle -> Unit

        is ImportState.Running -> AlertDialog(
            onDismissRequest = {},
            title = { Text("Importing subscriptions") },
            text = {
                Column {
                    Text(if (state.total == 0) "Reading the file…" else "${state.done} of ${state.total} feeds")
                    if (state.total > 0) {
                        LinearProgressIndicator(
                            progress = { state.done.toFloat() / state.total },
                            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                        )
                    } else {
                        LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 12.dp))
                    }
                }
            },
            confirmButton = {},
        )

        is ImportState.Failed -> AlertDialog(
            onDismissRequest = { onFinish(false) },
            title = { Text("Couldn't import") },
            text = { Text(state.message) },
            confirmButton = { TextButton(onClick = { onFinish(false) }) { Text("OK") } },
        )

        is ImportState.Finished -> AlertDialog(
            onDismissRequest = { onFinish(false) },
            title = { Text("Imported ${state.imported.size} podcasts") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (state.skipped > 0) Text("${state.skipped} were already subscribed.")
                    if (state.failed.isNotEmpty()) {
                        Text(
                            "${state.failed.size} couldn't be added:",
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                        for (line in state.failed) Text("• $line", style = MaterialTheme.typography.bodySmall)
                    }
                    if (state.imported.isNotEmpty()) {
                        Text(
                            "Start each new podcast from its newest episode? Older episodes are marked played, so " +
                                "only new ones are downloaded automatically.",
                            modifier = Modifier.padding(top = 12.dp),
                        )
                    }
                }
            },
            confirmButton = {
                if (state.imported.isNotEmpty()) {
                    TextButton(onClick = { onFinish(true) }) { Text("Mark older as played") }
                } else {
                    TextButton(onClick = { onFinish(false) }) { Text("OK") }
                }
            },
            dismissButton = {
                if (state.imported.isNotEmpty()) TextButton(onClick = { onFinish(false) }) { Text("Keep all unplayed") }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PodcastScreen(
    detail: PodcastDetail,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onUnsubscribe: () -> Unit,
    onOpenEpisode: (Episode) -> Unit,
    onShowEpisode: (Episode) -> Unit,
    onSetPlayed: (Episode, Boolean) -> Unit,
    onDownload: (Episode) -> Unit,
    onCancelDownload: (Episode) -> Unit,
    onDeleteDownload: (Episode) -> Unit,
    onSetQueued: (Episode, Boolean) -> Unit,
    onMarkAllPlayed: () -> Unit,
    onSetAutoDownload: (Boolean, Int) -> Unit,
    onSetQueueMode: (QueueMode) -> Unit,
    onSetLanguage: (String?) -> Unit,
    onPlayNext: (Episode) -> Unit,
    onMarkOlderPlayed: () -> Unit,
    onDismissMarkOlderPlayed: () -> Unit,
    onDismissMessage: () -> Unit,
    retranscription: Retranscription,
) {
    var menuOpen by remember { mutableStateOf(false) }
    var confirmUnsubscribe by remember { mutableStateOf(false) }
    var confirmRetranscribe by remember { mutableStateOf(false) }
    var editAutoDownload by remember { mutableStateOf(false) }
    var editLanguage by remember { mutableStateOf(false) }
    var notesExpanded by rememberSaveable { mutableStateOf(false) }
    val podcast = detail.podcast
    val notes = remember(podcast?.description) { ShowNotes.parse(podcast?.description) }
    val uriHandler = LocalUriHandler.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(podcast?.title.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { TextButton(onClick = onBack) { Text("‹ Podcasts") } },
                actions = {
                    TextButton(onClick = onRefresh, enabled = !detail.refreshing) { Text("Refresh") }
                    TextButton(onClick = { menuOpen = true }) { Text("⋮") }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(text = { Text("Downloads and Up Next…") }, onClick = {
                            menuOpen = false
                            editAutoDownload = true
                        })
                        DropdownMenuItem(
                            text = {
                                val language = podcast?.languageOverride ?: podcast?.language
                                Text(
                                    "Language" +
                                        (
                                            language?.let {
                                                ": " + Languages.nativeName(ShowFilters.baseLanguage(it) ?: it)
                                            }
                                                ?: ""
                                            ) +
                                        "…",
                                )
                            },
                            onClick = {
                                menuOpen = false
                                editLanguage = true
                            },
                        )
                        if (detail.retranscribable.isNotEmpty()) {
                            DropdownMenuItem(text = { Text("Re-transcribe downloaded episodes…") }, onClick = {
                                menuOpen = false
                                confirmRetranscribe = true
                            })
                        }
                        DropdownMenuItem(text = { Text("Mark all as played") }, onClick = {
                            menuOpen = false
                            onMarkAllPlayed()
                        })
                        DropdownMenuItem(text = { Text("Unsubscribe") }, onClick = {
                            menuOpen = false
                            confirmUnsubscribe = true
                        })
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(bottom = 32.dp),
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            item(key = "header") {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Artwork(podcast?.artworkUrl, 96.dp, Modifier.padding(end = 16.dp))
                        Column {
                            podcast?.author?.let {
                                Text(
                                    it,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            if (detail.hasTranscripts) {
                                Text(
                                    "Has transcripts",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier
                                        .padding(vertical = 2.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(MaterialTheme.colorScheme.tertiaryContainer)
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                            podcast?.categories?.let {
                                Text(
                                    it,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            podcast?.link?.let { ShowNotes.safeUrl(it) }?.let { url ->
                                TextButton(onClick = { uriHandler.openUri(url) }) { Text("Website") }
                            }
                        }
                    }
                    if (notes.isNotEmpty()) {
                        val shown = if (notesExpanded) notes else notes.take(1)
                        ShowNotesText(
                            shown,
                            Modifier.padding(top = 4.dp),
                            maxLines = if (notesExpanded) Int.MAX_VALUE else COLLAPSED_NOTES_LINES,
                        )
                        if (notes.size > 1 || notes.first().text.length > COLLAPSED_NOTES_CHARS || notesExpanded) {
                            TextButton(onClick = { notesExpanded = !notesExpanded }) {
                                Text(if (notesExpanded) "Less" else "More")
                            }
                        }
                    }
                    if (detail.refreshing) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
                    podcast?.let {
                        RefreshStatus(it.lastRefreshedAt, it.lastRefreshError, it.autoDownload, it.keepLatest)
                    }
                    retranscription.status?.let { RetranscriptionBanner(it, retranscription.onCancel) }
                    detail.message?.let { message ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                            Text(message, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            TextButton(onClick = onDismissMessage) { Text("OK") }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "${detail.episodes.size} episodes",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                HorizontalDivider()
            }
            items(detail.episodes, key = { it.id }) { episode ->
                EpisodeRow(
                    episode,
                    podcastArtwork = podcast?.artworkUrl,
                    onClick = {
                        when {
                            episode.uri != null -> onOpenEpisode(episode)
                            episode.download == null || episode.download == DownloadState.Failed -> onDownload(episode)
                        }
                    },
                    onShowDetails = { onShowEpisode(episode) },
                    onSetPlayed = { played -> onSetPlayed(episode, played) },
                    onDownload = { onDownload(episode) },
                    onCancelDownload = { onCancelDownload(episode) },
                    onDeleteDownload = { onDeleteDownload(episode) },
                    onSetQueued = { queued -> onSetQueued(episode, queued) },
                    onPlayNext = { onPlayNext(episode) },
                )
                HorizontalDivider()
            }
        }
    }

    if (editAutoDownload && podcast != null) {
        AutoDownloadDialog(
            enabled = podcast.autoDownload,
            keepLatest = podcast.keepLatest,
            queueMode = podcast.queueMode,
            onSave = { on, keep, mode ->
                editAutoDownload = false
                onSetAutoDownload(on, keep)
                if (mode != podcast.queueMode) onSetQueueMode(mode)
            },
            onDismiss = { editAutoDownload = false },
        )
    }

    if (editLanguage && podcast != null) {
        val feed = ShowFilters.baseLanguage(podcast.language)
        LanguageDialog(
            current = ShowFilters.baseLanguage(podcast.languageOverride),
            defaultLabel =
                feed?.let { "From the feed (${Languages.nativeName(it)})" } ?: "Study language (feed states none)",
            onChoose = { language ->
                editLanguage = false
                onSetLanguage(language)
            },
            onDismiss = { editLanguage = false },
        )
    }

    if (detail.offerMarkOlderPlayed) {
        val unplayed = detail.episodes.count { it.playedAt == null }
        AlertDialog(
            onDismissRequest = onDismissMarkOlderPlayed,
            title = { Text("Start from the newest episode?") },
            text = {
                Text(
                    "This podcast has $unplayed episodes. Mark all but the newest as played, so only new " +
                        "episodes show as unplayed and get downloaded automatically. You can still play any of them.",
                )
            },
            confirmButton = { TextButton(onClick = onMarkOlderPlayed) { Text("Mark older as played") } },
            dismissButton = { TextButton(onClick = onDismissMarkOlderPlayed) { Text("Keep all unplayed") } },
        )
    }

    if (confirmRetranscribe) {
        RetranscribeDialog(
            count = detail.retranscribable.size,
            what = "downloaded episodes of \"${podcast?.title.orEmpty()}\"",
            onConfirm = {
                confirmRetranscribe = false
                retranscription.onStart(detail.retranscribable)
            },
            onDismiss = { confirmRetranscribe = false },
        )
    }

    if (confirmUnsubscribe) {
        AlertDialog(
            onDismissRequest = { confirmUnsubscribe = false },
            title = { Text("Unsubscribe?") },
            text = { Text("\"${podcast?.title.orEmpty()}\" and the transcripts of its episodes will be removed.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmUnsubscribe = false
                    onUnsubscribe()
                }) { Text("Unsubscribe") }
            },
            dismissButton = { TextButton(onClick = { confirmUnsubscribe = false }) { Text("Cancel") } },
        )
    }
}

private val KEEP_LATEST_CHOICES = listOf(1, 3, 5, 10)
private val QUEUE_MODE_LABELS = listOf(
    QueueMode.End to "At the end",
    QueueMode.Front to "At the front",
    QueueMode.Off to "No",
)
private const val COLLAPSED_NOTES_CHARS = 200
private const val COLLAPSED_NOTES_LINES = 4

@Composable
private fun AutoDownloadDialog(
    enabled: Boolean,
    keepLatest: Int,
    queueMode: QueueMode,
    onSave: (Boolean, Int, QueueMode) -> Unit,
    onDismiss: () -> Unit,
) {
    var on by remember { mutableStateOf(enabled) }
    var keep by remember { mutableStateOf(keepLatest) }
    var mode by remember { mutableStateOf(queueMode) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Downloads and Up Next") },
        text = {
            Column {
                Row(
                    Modifier.fillMaxWidth().clickable { on = !on },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Download new episodes", modifier = Modifier.weight(1f))
                    Switch(checked = on, onCheckedChange = { on = it })
                }
                Text(
                    "Keep the newest unplayed episodes downloaded:",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 12.dp),
                )
                Row {
                    for (n in KEEP_LATEST_CHOICES) {
                        FilterChip(
                            selected = keep == n,
                            onClick = { keep = n },
                            enabled = on,
                            label = { Text("$n") },
                            modifier = Modifier.padding(end = 8.dp),
                        )
                    }
                }
                Text(
                    "New downloads join Up Next:",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 12.dp),
                )
                Row {
                    for ((choice, label) in QUEUE_MODE_LABELS) {
                        FilterChip(
                            selected = mode == choice,
                            onClick = { mode = choice },
                            label = { Text(label) },
                            modifier = Modifier.padding(end = 8.dp),
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(on, keep, mode) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private val timeFormat: DateTimeFormatter = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)

@Composable
private fun RefreshStatus(lastRefreshedAt: Long?, error: String?, autoDownload: Boolean, keepLatest: Int) {
    val updated = lastRefreshedAt?.let {
        "Updated " + Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(timeFormat)
    }
    val downloads = if (autoDownload) "keeps the newest $keepLatest downloaded" else "automatic downloads off"
    Text(
        listOfNotNull(updated, downloads).joinToString(" · "),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp),
    )
    error?.let {
        Text(
            "Last refresh failed: $it",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
    }
}

internal fun downloadLabel(episode: Episode): String? = when {
    episode.uri != null -> "Downloaded"

    episode.audioUrl == null -> "No audio"

    else -> when (episode.download) {
        DownloadState.Queued -> "Waiting to download"

        DownloadState.Downloading -> episode.audioBytes?.takeIf { it > 0 }
            ?.let { "Downloading ${(100 * episode.downloadedBytes / it).coerceIn(0, 99)}%" }
            ?: "Downloading ${episode.downloadedBytes / (1024 * 1024)} MB"

        DownloadState.Failed -> "Download failed"

        null -> null
    }
}

private val dateFormat: DateTimeFormatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)

internal fun formatDate(ms: Long): String = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(dateFormat)

@Composable
private fun EpisodeRow(
    episode: Episode,
    podcastArtwork: String?,
    onClick: () -> Unit,
    onShowDetails: () -> Unit,
    onSetPlayed: (Boolean) -> Unit,
    onDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onDeleteDownload: () -> Unit,
    onSetQueued: (Boolean) -> Unit,
    onPlayNext: () -> Unit,
) {
    val playable = episode.uri != null
    val progress = episode.progress
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = playable || episode.audioUrl != null, onClick = onClick)
            .padding(start = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (episode.artworkUrl != null && episode.artworkUrl != podcastArtwork) {
            Artwork(episode.artworkUrl, ListArtworkSize, Modifier.padding(end = 12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                episode.title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = if (progress == EpisodeProgress.Played) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            )
            val details = listOfNotNull(
                episode.publishedAt?.let(::formatDate),
                when (progress) {
                    EpisodeProgress.Played -> "Played"

                    EpisodeProgress.InProgress if episode.durationMs > episode.positionMs ->
                        "${formatTime(episode.durationMs - episode.positionMs)} left"

                    else -> episode.durationMs.takeIf { it > 0 }?.let { formatTime(it) }
                },
                downloadLabel(episode),
            )
            Text(
                details.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (episode.download == DownloadState.Downloading) {
                val total = episode.audioBytes?.takeIf { it > 0 }
                if (total != null) {
                    LinearProgressIndicator(
                        progress = { (episode.downloadedBytes.toFloat() / total).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp, end = 8.dp),
                    )
                } else {
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp, end = 8.dp))
                }
            }
            episode.downloadError?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (episode.download == DownloadState.Failed) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
        Box {
            TextButton(onClick = { menuOpen = true }) { Text("⋮") }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(text = { Text("Episode details") }, onClick = {
                    menuOpen = false
                    onShowDetails()
                })
                val action: Pair<String, () -> Unit>? = when {
                    playable -> "Delete download" to onDeleteDownload

                    episode.download == DownloadState.Queued || episode.download == DownloadState.Downloading ->
                        "Cancel download" to onCancelDownload

                    episode.audioUrl != null -> "Download" to onDownload

                    else -> null
                }
                action?.let { (label, run) ->
                    DropdownMenuItem(text = { Text(label) }, onClick = {
                        menuOpen = false
                        run()
                    })
                }
                val queued = episode.queuePosition != null
                if (queued || (progress != EpisodeProgress.Played && episode.audioUrl != null)) {
                    DropdownMenuItem(
                        text = { Text(if (queued) "Remove from Up Next" else "Add to Up Next") },
                        onClick = {
                            menuOpen = false
                            onSetQueued(!queued)
                        },
                    )
                }
                if (progress != EpisodeProgress.Played && episode.audioUrl != null) {
                    DropdownMenuItem(text = { Text("Play next") }, onClick = {
                        menuOpen = false
                        onPlayNext()
                    })
                }
                val played = progress == EpisodeProgress.Played
                DropdownMenuItem(
                    text = { Text(if (played) "Mark as unplayed" else "Mark as played") },
                    onClick = {
                        menuOpen = false
                        onSetPlayed(!played)
                    },
                )
            }
        }
    }
}
