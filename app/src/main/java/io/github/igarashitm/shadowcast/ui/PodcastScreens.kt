package io.github.igarashitm.shadowcast.ui

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.igarashitm.shadowcast.R
import io.github.igarashitm.shadowcast.data.Episode
import io.github.igarashitm.shadowcast.data.EpisodeFilter
import io.github.igarashitm.shadowcast.data.EpisodeProgress
import io.github.igarashitm.shadowcast.data.EpisodeSort
import io.github.igarashitm.shadowcast.data.LibraryPage
import io.github.igarashitm.shadowcast.data.PodcastOrder
import io.github.igarashitm.shadowcast.data.PodcastSection
import io.github.igarashitm.shadowcast.data.PodcastSort
import io.github.igarashitm.shadowcast.data.PodcastSorting
import io.github.igarashitm.shadowcast.data.QueueMode
import io.github.igarashitm.shadowcast.data.db.DownloadState
import io.github.igarashitm.shadowcast.data.db.PodcastWithCount
import io.github.igarashitm.shadowcast.data.primaryCategory
import io.github.igarashitm.shadowcast.data.progress
import io.github.igarashitm.shadowcast.feed.AppleCategories
import io.github.igarashitm.shadowcast.feed.FeedText
import io.github.igarashitm.shadowcast.feed.FeedUrls
import io.github.igarashitm.shadowcast.feed.SearchAsYouType
import io.github.igarashitm.shadowcast.feed.SearchPage
import io.github.igarashitm.shadowcast.feed.SearchResult
import io.github.igarashitm.shadowcast.feed.ShowFilters
import io.github.igarashitm.shadowcast.feed.ShowNotes
import io.github.igarashitm.shadowcast.language.Languages
import java.text.Collator
import java.util.Locale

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
    onSort: (PodcastSort) -> Unit,
) {
    val locale = LocalConfiguration.current.locales[0]
    val collator = remember(locale) { Collator.getInstance(locale).apply { strength = Collator.SECONDARY } }
    val names = categoryNames()
    val name = { category: String -> names[category] ?: category }
    val chips = remember(library.primaries, collator, names) { PodcastSorting.chips(library.primaries, collator, name) }
    val sections = remember(library, collator, names) {
        PodcastSorting.sections(library.shown, library.sort, collator, { it.primaryCategory }, name)
    }
    PullToRefreshBox(isRefreshing = refreshing, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
        Column {
            if (library.podcasts.size > 1) {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    ShowFilterChips(
                        library.filters,
                        library.languageChoices,
                        chips.map { it.first },
                        onFilters,
                        transcriptsToggle = library.anyTranscripts || library.filters.hasTranscripts,
                        labelCategories = true,
                        categoryCounts = chips.toMap(),
                        leading = { PodcastSortButton(library.sort, onSort) },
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
                PodcastListContent(sections, contentPadding, onOpen, name)
            }
        }
    }
}

@Composable
private fun PodcastListContent(
    sections: List<PodcastSection>,
    contentPadding: PaddingValues,
    onOpen: (Long) -> Unit,
    categoryName: (String) -> String,
) {
    if (sections.all { it.podcasts.isEmpty() }) {
        Box(Modifier.fillMaxSize().padding(contentPadding).padding(32.dp), contentAlignment = Alignment.Center) {
            Text(
                stringResource(R.string.library_podcasts_empty),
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
        for (section in sections) {
            if (section.grouped) {
                item(key = "header-${section.category}") {
                    Text(
                        section.category?.let(categoryName) ?: stringResource(R.string.library_no_category),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
            podcastItems(section.podcasts, onOpen)
        }
    }
}

private fun LazyListScope.podcastItems(podcasts: List<PodcastWithCount>, onOpen: (Long) -> Unit) {
    items(podcasts, key = { it.podcast.id }) { item ->
        Card(Modifier.fillMaxWidth().clickable { onOpen(item.podcast.id) }) {
            Row(Modifier.padding(12.dp)) {
                Artwork(item.podcast.artworkUrl, 56.dp, Modifier.padding(end = 12.dp))
                Column(Modifier.weight(1f)) {
                    Text(item.podcast.title, style = MaterialTheme.typography.titleMedium)
                    val summary = listOfNotNull(
                        item.podcast.author,
                        item.latestPublishedAt?.let { recentDate(it) },
                        episodeCount(item.episodeCount),
                        item.unplayedCount.takeIf { it > 0 }
                            ?.let { pluralStringResource(R.plurals.library_unplayed_count, it, it) },
                        item.podcast.lastRefreshError?.let {
                            stringResource(R.string.library_last_refresh_failed_short)
                        },
                    )
                    Text(
                        summary.joinToString(stringResource(R.string.common_separator)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/**
 * Adding a podcast: search Apple's directory as you type, with the filters there from the start,
 * or paste a feed address and subscribe with Enter. Results stay on screen while the next search
 * runs, and after a failed one with what went wrong.
 */
@Composable
fun AddPodcastDialog(
    state: AddPodcastState,
    subscribedFeeds: Set<String>,
    onSubscribe: (String) -> Unit,
    onInput: (String) -> Unit,
    onSearch: (String) -> Unit,
    onSearchFilters: (ShowFilters) -> Unit,
    onImportOpml: () -> Unit,
    onDismiss: () -> Unit,
    preview: PreviewActions,
) {
    var input by rememberSaveable { mutableStateOf("") }
    val isAddress = SearchAsYouType.looksLikeAddress(input)
    val submit = { if (input.isNotBlank()) (if (isAddress) onSubscribe(input) else onSearch(input)) }
    val page = state.page
    val resultsState = rememberLazyListState()
    val shown = state.preview
    if (shown != null) {
        PreviewDialog(shown, subscribing = state.subscribing, message = state.message, actions = preview)
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.library_add_podcast)) },
        text = {
            Column {
                OutlinedTextField(
                    value = input,
                    onValueChange = {
                        input = it
                        onInput(it)
                    },
                    label = { Text(stringResource(R.string.library_add_search_label)) },
                    placeholder = { Text(stringResource(R.string.library_add_placeholder)) },
                    singleLine = true,
                    enabled = !state.subscribing,
                    keyboardOptions = KeyboardOptions(imeAction = if (isAddress) ImeAction.Go else ImeAction.Search),
                    keyboardActions = KeyboardActions(onGo = { submit() }, onSearch = { submit() }),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (state.searching || state.subscribing) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
                }
                state.message?.let {
                    Text(
                        it.asString(),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                if (state.failedDirectories.isNotEmpty()) {
                    Text(
                        stringResource(
                            R.string.library_search_directory_failed,
                            state.failedDirectories.joinToString { it.displayName },
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                ShowFilterChips(
                    page.filters,
                    page.languageChoices,
                    page.categories,
                    onSearchFilters,
                    detecting = page.detecting,
                    searchToggles = true,
                    labelCategories = true,
                )
                val chart = page.chart
                if (chart != null && page.results.isNotEmpty()) {
                    Text(
                        stringResource(
                            R.string.library_chart_title,
                            categoryLabel(chart.category),
                            Locale("", chart.country.uppercase()).displayCountry,
                        ),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                if (page.query.isNotEmpty() || chart != null) {
                    SearchResults(
                        page,
                        subscribedFeeds,
                        preview.onOpen,
                        onSearchFilters,
                        searching = state.searching,
                        listState = resultsState,
                    )
                } else {
                    TextButton(
                        onClick = onImportOpml,
                        enabled = !state.subscribing,
                        modifier = Modifier.padding(top = 8.dp),
                    ) {
                        Text(stringResource(R.string.library_import_opml))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = submit, enabled = !state.subscribing && input.isNotBlank()) {
                Text(stringResource(if (isAddress) R.string.library_subscribe else R.string.library_search))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}

@Composable
private fun SearchResults(
    page: SearchPage,
    subscribedFeeds: Set<String>,
    onPreview: (SearchResult) -> Unit,
    onFilters: (ShowFilters) -> Unit,
    searching: Boolean,
    listState: LazyListState,
) {
    if (page.results.isEmpty()) {
        if (!searching) {
            Text(
                stringResource(R.string.library_no_results, page.query),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 12.dp),
            )
        }
        return
    }
    if (page.hiddenByFilters) {
        val category = page.filters.category
        if (category != null) {
            Column {
                Text(
                    pluralStringResource(
                        R.plurals.library_search_not_in_category,
                        page.results.size,
                        Formats.number(page.results.size.toLong()),
                        page.query,
                        categoryLabel(category),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 12.dp),
                )
                TextButton(onClick = { onFilters(page.filters.copy(category = null)) }) {
                    Text(stringResource(R.string.library_clear_category))
                }
            }
        } else {
            FilteredOut(page.results.size, page.filters, onClear = { onFilters(ShowFilters()) })
        }
        return
    }
    LazyColumn(Modifier.padding(top = 8.dp).heightIn(max = 360.dp), state = listState) {
        items(page.shown, key = { it.feedUrl }) { result ->
            val subscribed = FeedUrls.normalize(result.feedUrl) in subscribedFeeds
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onPreview(result) }
                    .padding(vertical = 6.dp),
            ) {
                Artwork(result.artworkUrl, ListArtworkSize, Modifier.padding(end = 12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        listOfNotNull(
                            result.chartRank?.let { stringResource(R.string.library_chart_rank, it) },
                            result.title ?: stringResource(R.string.library_untitled),
                        ).joinToString(" "),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    val details = listOfNotNull(
                        result.author,
                        result.releasedAt?.let { recentDate(it) },
                        result.genres.firstOrNull()?.let { categoryLabel(it) },
                        result.episodeCount?.let { episodeCount(it) },
                        if (result.explicit) stringResource(R.string.library_explicit) else null,
                        if (subscribed) stringResource(R.string.library_subscribed) else null,
                    )
                    Text(
                        details.joinToString(stringResource(R.string.common_separator)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** What a search result's preview page can do. */
class PreviewActions(
    val onOpen: (SearchResult) -> Unit,
    val onBack: () -> Unit,
    val onSubscribe: (String) -> Unit,
    val onOpenSubscribed: (Long) -> Unit,
)

/**
 * A search result's page before subscribing, read-only: the show from its feed and its latest
 * episodes. Back (the button or the system gesture) returns to the results as they were.
 */
@Composable
private fun PreviewDialog(state: PreviewState, subscribing: Boolean, message: UiText?, actions: PreviewActions) {
    val result = state.result
    val preview = state.preview
    AlertDialog(
        onDismissRequest = actions.onBack,
        title = {
            Text(preview?.title ?: result.title ?: stringResource(R.string.library_untitled))
        },
        text = {
            LazyColumn(Modifier.heightIn(max = 480.dp)) {
                item(key = "header") { PreviewHeader(state, subscribing, message) }
                if (preview != null && preview.latest.isNotEmpty()) {
                    item(key = "latest") {
                        Text(
                            stringResource(R.string.library_preview_latest),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                        )
                    }
                    items(preview.latest) { episode ->
                        Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                            Text(episode.title, style = MaterialTheme.typography.bodyMedium)
                            val details = listOfNotNull(
                                episode.publishedAt?.let(::formatDate),
                                episode.durationMs?.takeIf { it > 0 }?.let(::formatTime),
                            )
                            if (details.isNotEmpty()) {
                                Text(
                                    details.joinToString(stringResource(R.string.common_separator)),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            val subscribedId = state.subscribedId
            if (subscribedId != null) {
                TextButton(onClick = { actions.onOpenSubscribed(subscribedId) }) {
                    Text(stringResource(R.string.library_open))
                }
            } else {
                TextButton(onClick = { actions.onSubscribe(result.feedUrl) }, enabled = !subscribing) {
                    Text(stringResource(R.string.library_subscribe))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = actions.onBack) { Text(stringResource(R.string.library_preview_back)) }
        },
    )
}

@Composable
private fun PreviewHeader(state: PreviewState, subscribing: Boolean, message: UiText?) {
    val result = state.result
    val preview = state.preview
    Column {
        Row {
            Artwork(preview?.artworkUrl ?: result.artworkUrl, 96.dp, Modifier.padding(end = 16.dp))
            Column {
                (preview?.author ?: result.author)?.let {
                    Text(it, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                }
                if (preview?.hasTranscripts == true) {
                    Text(
                        stringResource(R.string.library_has_transcripts),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier
                            .padding(vertical = 2.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.tertiaryContainer)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                val details = listOfNotNull(
                    result.genres.firstOrNull()?.let { categoryLabel(it) },
                    preview?.episodeCount?.let { episodeCount(it) },
                    if (state.subscribedId != null) stringResource(R.string.library_subscribed) else null,
                )
                Text(
                    details.joinToString(stringResource(R.string.common_separator)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if ((preview == null && state.error == null) || subscribing) {
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 12.dp))
        }
        (state.error ?: message)?.let {
            Text(
                it.asString(),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 12.dp),
            )
        }
        val notes = remember(preview?.description) { ShowNotes.parse(preview?.description) }
        if (notes.isNotEmpty()) {
            ShowNotesText(notes, Modifier.padding(top = 8.dp), maxLines = COLLAPSED_NOTES_LINES * 2)
        }
    }
}

/** "Published …" for an episode row (#79), or null when the feed gives no date. */
@Composable
internal fun publishedDate(ms: Long?): String? {
    ms ?: return null
    val context = LocalContext.current
    val published = PublishedDate.of(ms, System.currentTimeMillis(), DateFormat.is24HourFormat(context))
    val time = published.time.orEmpty()
    return when (val date = published.date) {
        RecentDate.Today -> stringResource(R.string.library_published_today, time)
        RecentDate.Yesterday -> stringResource(R.string.library_published_yesterday, time)
        is RecentDate.DaysAgo -> pluralStringResource(R.plurals.library_published_days_ago, date.days, date.days)
        is RecentDate.On -> stringResource(R.string.library_published_on, date.text)
    }
}

/** A show's latest episode date as the lists show it ([RecentDate]). */
@Composable
internal fun recentDate(ms: Long): String = when (val date = RecentDate.of(ms, System.currentTimeMillis())) {
    RecentDate.Today -> stringResource(R.string.library_date_today)
    RecentDate.Yesterday -> stringResource(R.string.library_date_yesterday)
    is RecentDate.DaysAgo -> pluralStringResource(R.plurals.library_date_days_ago, date.days, date.days)
    is RecentDate.On -> date.text
}

/** Apple's top-level categories in the device's language; others (subcategories) as Apple names them. */
private val CATEGORY_LABELS = mapOf(
    "Arts" to R.string.category_arts,
    "Business" to R.string.category_business,
    "Comedy" to R.string.category_comedy,
    "Education" to R.string.category_education,
    "Fiction" to R.string.category_fiction,
    "Government" to R.string.category_government,
    "Health & Fitness" to R.string.category_health_fitness,
    "History" to R.string.category_history,
    "Kids & Family" to R.string.category_kids_family,
    "Leisure" to R.string.category_leisure,
    "Music" to R.string.category_music,
    "News" to R.string.category_news,
    "Religion & Spirituality" to R.string.category_religion_spirituality,
    "Science" to R.string.category_science,
    "Society & Culture" to R.string.category_society_culture,
    "Sports" to R.string.category_sports,
    "Technology" to R.string.category_technology,
    "True Crime" to R.string.category_true_crime,
    "TV & Film" to R.string.category_tv_film,
)

@Composable
private fun categoryLabel(category: String): String = CATEGORY_LABELS[category]?.let { stringResource(it) }
    ?: if (category == AppleCategories.OTHER) stringResource(R.string.category_other) else category

/** Every top-level category's shown name, and Other's, for sorting by name outside composition. */
@Composable
private fun categoryNames(): Map<String, String> =
    (ShowFilters.TOP_LEVEL_CATEGORIES + AppleCategories.OTHER).associateWith { categoryLabel(it) }

private val PODCAST_ORDER_LABELS = listOf(
    PodcastOrder.Title to R.string.library_sort_title,
    PodcastOrder.Subscribed to R.string.library_sort_subscribed,
    PodcastOrder.Category to R.string.library_sort_category,
    PodcastOrder.Updated to R.string.library_sort_updated,
)

/** The Podcasts tab's order: "Sort: Title ↑", opening the four orders and the direction. */
@Composable
private fun PodcastSortButton(sort: PodcastSort, onSort: (PodcastSort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val label = PODCAST_ORDER_LABELS.first { it.first == sort.order }.second
    Box {
        TextButton(onClick = { open = true }) {
            Text(stringResource(R.string.library_sort_button, stringResource(label), if (sort.ascending) "↑" else "↓"))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for ((order, name) in PODCAST_ORDER_LABELS) {
                DropdownMenuItem(
                    text = { Text(stringResource(name)) },
                    leadingIcon = { RadioButton(selected = order == sort.order, onClick = null) },
                    onClick = {
                        open = false
                        if (order != sort.order) onSort(PodcastSort(order))
                    },
                )
            }
            HorizontalDivider()
            for (ascending in listOf(true, false)) {
                DropdownMenuItem(
                    text = {
                        Text(
                            stringResource(
                                if (ascending) R.string.library_sort_ascending else R.string.library_sort_descending,
                            ),
                        )
                    },
                    leadingIcon = { RadioButton(selected = ascending == sort.ascending, onClick = null) },
                    onClick = {
                        open = false
                        if (ascending != sort.ascending) onSort(sort.copy(ascending = ascending))
                    },
                )
            }
        }
    }
}

/**
 * Filter chips for a list of shows, shared by search and the library: languages (with All),
 * then the toggles that apply to the list, then [categories] ([labelCategories] shows Apple's
 * top-level ones in the device's language). Each change replaces [filters].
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
    labelCategories: Boolean = false,
    categoryCounts: Map<String, Int> = emptyMap(),
    leading: (@Composable () -> Unit)? = null,
) {
    Row(
        Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading?.invoke()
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
            label = {
                Text(
                    stringResource(
                        if (detecting) R.string.library_filter_all_detecting else R.string.library_filter_all,
                    ),
                )
            },
        )
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (transcriptsToggle) {
            FilterChip(
                selected = filters.hasTranscripts,
                onClick = { onFilters(filters.copy(hasTranscripts = !filters.hasTranscripts)) },
                label = { Text(stringResource(R.string.library_has_transcripts)) },
            )
        }
        if (searchToggles) {
            FilterChip(
                selected = filters.activeOnly,
                onClick = { onFilters(filters.copy(activeOnly = !filters.activeOnly)) },
                label = { Text(stringResource(R.string.library_filter_active)) },
            )
            FilterChip(
                selected = filters.hideExplicit,
                onClick = { onFilters(filters.copy(hideExplicit = !filters.hideExplicit)) },
                label = { Text(stringResource(R.string.library_filter_hide_explicit)) },
            )
        }
        for (category in categories) {
            FilterChip(
                selected = filters.category == category,
                onClick = { onFilters(filters.copy(category = category.takeIf { filters.category != it })) },
                label = {
                    val label = if (labelCategories) categoryLabel(category) else category
                    Text(categoryCounts[category]?.let { "$label $it" } ?: label)
                },
            )
        }
    }
}

/** What to say when filters hide every show in a list of [total]. */
@Composable
private fun FilteredOut(total: Int, filters: ShowFilters, onClear: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(
            pluralStringResource(R.plurals.library_filtered_out, total, total, describe(filters)),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(top = 12.dp),
        )
        TextButton(onClick = onClear) { Text(stringResource(R.string.library_clear_filters)) }
    }
}

/** The active filters in words, for the empty state, e.g. "English, Technology, with transcripts". */
@Composable
private fun describe(filters: ShowFilters): String = listOfNotNull(
    filters.language?.let { ShowFilters.languageName(it) },
    filters.category,
    if (filters.activeOnly) stringResource(R.string.library_filter_desc_active) else null,
    if (filters.hideExplicit) stringResource(R.string.library_filter_desc_no_explicit) else null,
    if (filters.hasTranscripts) stringResource(R.string.library_filter_desc_transcripts) else null,
).joinToString(stringResource(R.string.library_filter_desc_separator))

private val EPISODE_FILTER_LABELS = listOf(
    EpisodeFilter.All to R.string.library_filter_all,
    EpisodeFilter.Unplayed to R.string.library_filter_unplayed,
    EpisodeFilter.Played to R.string.library_filter_played,
)

/** All / Unplayed / Played on a podcast's page. */
@Composable
private fun EpisodeFilterChips(filter: EpisodeFilter, onFilter: (EpisodeFilter) -> Unit) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for ((value, label) in EPISODE_FILTER_LABELS) {
            FilterChip(
                selected = filter == value,
                onClick = { onFilter(value) },
                label = { Text(stringResource(label)) },
            )
        }
    }
}

/** The page's order, saved per podcast: tap to choose newest or oldest first. */
@Composable
private fun SortButton(sort: EpisodeSort, onSort: (EpisodeSort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val label = { it: EpisodeSort ->
        if (it == EpisodeSort.NewestFirst) R.string.library_sort_newest else R.string.library_sort_oldest
    }
    Box {
        TextButton(onClick = { open = true }) { Text(stringResource(label(sort)) + " ▾") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (option in EpisodeSort.entries) {
                DropdownMenuItem(
                    text = { Text(stringResource(label(option))) },
                    onClick = {
                        open = false
                        if (option != sort) onSort(option)
                    },
                )
            }
        }
    }
}

/** What to say when the episode filter hides every one of the podcast's [total] episodes. */
@Composable
private fun EpisodesFilteredOut(total: Int, filter: EpisodeFilter, onClear: () -> Unit, modifier: Modifier = Modifier) {
    val count = Formats.number(total.toLong())
    Column(modifier) {
        Text(
            if (filter == EpisodeFilter.Unplayed) {
                pluralStringResource(R.plurals.library_none_unplayed, total, count)
            } else {
                pluralStringResource(R.plurals.library_none_played, total, count)
            },
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(top = 12.dp),
        )
        TextButton(onClick = onClear) { Text(stringResource(R.string.library_clear_filters)) }
    }
}

/** "3 episodes", with the number in the device's format. */
@Composable
private fun episodeCount(count: Int): String =
    pluralStringResource(R.plurals.library_episode_count, count, Formats.number(count.toLong()))

/** Progress and outcome of an OPML import. */
@Composable
fun ImportDialog(state: ImportState, onFinish: (markOlderPlayed: Boolean) -> Unit) {
    when (state) {
        ImportState.Idle -> Unit

        is ImportState.Running -> AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.library_import_title)) },
            text = {
                Column {
                    Text(
                        if (state.total == 0) {
                            stringResource(R.string.library_import_reading)
                        } else {
                            pluralStringResource(
                                R.plurals.library_import_progress,
                                state.total,
                                state.done,
                                state.total,
                            )
                        },
                    )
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
            title = { Text(stringResource(R.string.library_import_failed_title)) },
            text = { Text(state.message.asString()) },
            confirmButton = { TextButton(onClick = { onFinish(false) }) { Text(stringResource(R.string.common_ok)) } },
        )

        is ImportState.Finished -> AlertDialog(
            onDismissRequest = { onFinish(false) },
            title = {
                Text(pluralStringResource(R.plurals.library_imported_title, state.imported.size, state.imported.size))
            },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (state.skipped > 0) {
                        Text(pluralStringResource(R.plurals.library_import_skipped, state.skipped, state.skipped))
                    }
                    if (state.failed.isNotEmpty()) {
                        Text(
                            pluralStringResource(
                                R.plurals.library_import_failed_count,
                                state.failed.size,
                                state.failed.size,
                            ),
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                        for (line in state.failed) {
                            Text("• ${line.asString()}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (state.imported.isNotEmpty()) {
                        Text(
                            stringResource(R.string.library_import_mark_older_text),
                            modifier = Modifier.padding(top = 12.dp),
                        )
                    }
                }
            },
            confirmButton = {
                if (state.imported.isNotEmpty()) {
                    TextButton(onClick = { onFinish(true) }) {
                        Text(stringResource(R.string.library_mark_older_played))
                    }
                } else {
                    TextButton(onClick = { onFinish(false) }) { Text(stringResource(R.string.common_ok)) }
                }
            },
            dismissButton = {
                if (state.imported.isNotEmpty()) {
                    TextButton(onClick = { onFinish(false) }) {
                        Text(stringResource(R.string.library_keep_all_unplayed))
                    }
                }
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
    onEpisodeFilter: (EpisodeFilter) -> Unit,
    onEpisodeSort: (EpisodeSort) -> Unit,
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
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets(0),
                title = { Text(podcast?.title.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    TextButton(onClick = onBack) { Text(stringResource(R.string.library_back_to_podcasts)) }
                },
                actions = {
                    TextButton(onClick = onRefresh, enabled = !detail.refreshing) {
                        Text(stringResource(R.string.library_refresh))
                    }
                    TextButton(onClick = { menuOpen = true }) { Text("⋮") }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.library_menu_downloads_and_up_next)) },
                            onClick = {
                                menuOpen = false
                                editAutoDownload = true
                            },
                        )
                        DropdownMenuItem(
                            text = {
                                val language = podcast?.languageOverride ?: podcast?.language
                                Text(
                                    language?.let {
                                        stringResource(
                                            R.string.library_menu_language_current,
                                            Languages.nativeName(ShowFilters.baseLanguage(it) ?: it),
                                        )
                                    } ?: stringResource(R.string.library_menu_language),
                                )
                            },
                            onClick = {
                                menuOpen = false
                                editLanguage = true
                            },
                        )
                        if (detail.retranscribable.isNotEmpty()) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.library_menu_retranscribe)) },
                                onClick = {
                                    menuOpen = false
                                    confirmRetranscribe = true
                                },
                            )
                        }
                        DropdownMenuItem(text = { Text(stringResource(R.string.library_mark_all_played)) }, onClick = {
                            menuOpen = false
                            onMarkAllPlayed()
                        })
                        DropdownMenuItem(text = { Text(stringResource(R.string.library_unsubscribe)) }, onClick = {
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
                                    stringResource(R.string.library_has_transcripts),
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
                                TextButton(onClick = { uriHandler.openUri(url) }) {
                                    Text(stringResource(R.string.library_website))
                                }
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
                                Text(stringResource(if (notesExpanded) R.string.library_less else R.string.common_more))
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
                            Text(
                                message.asString(),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = onDismissMessage) { Text(stringResource(R.string.common_ok)) }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            episodeCount(detail.episodes.size),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        podcast?.let { SortButton(it.episodeSort, onEpisodeSort) }
                    }
                    EpisodeFilterChips(detail.filter, onEpisodeFilter)
                }
                HorizontalDivider()
            }
            if (detail.shown.isEmpty() && detail.filter != EpisodeFilter.All && detail.episodes.isNotEmpty()) {
                item(key = "filteredOut") {
                    EpisodesFilteredOut(
                        detail.episodes.size,
                        detail.filter,
                        onClear = { onEpisodeFilter(EpisodeFilter.All) },
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            }
            items(detail.shown, key = { it.id }) { episode ->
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
            defaultLabel = feed?.let { stringResource(R.string.library_language_from_feed, Languages.nativeName(it)) }
                ?: stringResource(R.string.library_language_study_default),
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
            title = { Text(stringResource(R.string.library_start_newest_title)) },
            text = { Text(pluralStringResource(R.plurals.library_start_newest_text, unplayed, unplayed)) },
            confirmButton = {
                TextButton(onClick = onMarkOlderPlayed) { Text(stringResource(R.string.library_mark_older_played)) }
            },
            dismissButton = {
                TextButton(onClick = onDismissMarkOlderPlayed) {
                    Text(stringResource(R.string.library_keep_all_unplayed))
                }
            },
        )
    }

    if (confirmRetranscribe) {
        RetranscribeDialog(
            count = detail.retranscribable.size,
            what = stringResource(R.string.library_retranscribe_what, podcast?.title.orEmpty()),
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
            title = { Text(stringResource(R.string.library_unsubscribe_title)) },
            text = { Text(stringResource(R.string.library_unsubscribe_text, podcast?.title.orEmpty())) },
            confirmButton = {
                TextButton(onClick = {
                    confirmUnsubscribe = false
                    onUnsubscribe()
                }) { Text(stringResource(R.string.library_unsubscribe)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmUnsubscribe = false }) { Text(stringResource(R.string.common_cancel)) }
            },
        )
    }
}

private val KEEP_LATEST_CHOICES = listOf(1, 3, 5, 10)
internal val QUEUE_MODE_LABELS = listOf(
    QueueMode.End to R.string.library_queue_end,
    QueueMode.Front to R.string.library_queue_front,
    QueueMode.Off to R.string.library_queue_off,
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
        title = { Text(stringResource(R.string.library_downloads_and_up_next)) },
        text = {
            Column {
                Row(
                    Modifier.fillMaxWidth().clickable { on = !on },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.library_download_new), modifier = Modifier.weight(1f))
                    Switch(checked = on, onCheckedChange = { on = it })
                }
                Text(
                    stringResource(R.string.library_keep_newest),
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
                    stringResource(R.string.library_join_up_next),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 12.dp),
                )
                Row {
                    for ((choice, label) in QUEUE_MODE_LABELS) {
                        FilterChip(
                            selected = mode == choice,
                            onClick = { mode = choice },
                            label = { Text(stringResource(label)) },
                            modifier = Modifier.padding(end = 8.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(on, keep, mode) }) { Text(stringResource(R.string.common_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}

@Composable
private fun RefreshStatus(lastRefreshedAt: Long?, error: String?, autoDownload: Boolean, keepLatest: Int) {
    val updated = lastRefreshedAt?.let { stringResource(R.string.library_updated, Formats.dateTime(it)) }
    val downloads = if (autoDownload) {
        pluralStringResource(R.plurals.library_keeps_newest, keepLatest, keepLatest)
    } else {
        stringResource(R.string.library_auto_downloads_off)
    }
    Text(
        listOfNotNull(updated, downloads).joinToString(stringResource(R.string.common_separator)),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp),
    )
    error?.let {
        Text(
            stringResource(R.string.library_last_refresh_failed, storedFeedError(it).asString()),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
    }
}

@Composable
internal fun downloadLabel(episode: Episode): String? = when {
    episode.uri != null -> stringResource(R.string.library_downloaded)

    episode.audioUrl == null -> stringResource(R.string.library_no_audio)

    else -> when (episode.download) {
        DownloadState.Queued -> stringResource(R.string.library_waiting_to_download)

        DownloadState.Downloading -> episode.audioBytes?.takeIf { it > 0 }
            ?.let {
                stringResource(
                    R.string.library_downloading_percent,
                    (100 * episode.downloadedBytes / it).coerceIn(0, 99).toInt(),
                )
            }
            ?: stringResource(
                R.string.library_downloading_size,
                stringResource(R.string.common_megabytes, Formats.megabytes(episode.downloadedBytes)),
            )

        DownloadState.Failed -> stringResource(R.string.library_download_failed)

        null -> null
    }
}

internal fun formatDate(ms: Long): String = Formats.date(ms)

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
                    EpisodeProgress.Played -> stringResource(R.string.library_played)

                    EpisodeProgress.InProgress if episode.durationMs > episode.positionMs ->
                        stringResource(R.string.library_time_left, formatTime(episode.durationMs - episode.positionMs))

                    else -> episode.durationMs.takeIf { it > 0 }?.let { formatTime(it) }
                },
                downloadLabel(episode),
            )
            Text(
                details.joinToString(stringResource(R.string.common_separator)),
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
                    storedDownloadError(it).asString(),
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
                DropdownMenuItem(text = { Text(stringResource(R.string.library_episode_details)) }, onClick = {
                    menuOpen = false
                    onShowDetails()
                })
                val action: Pair<Int, () -> Unit>? = when {
                    playable -> R.string.library_delete_download to onDeleteDownload

                    episode.download == DownloadState.Queued || episode.download == DownloadState.Downloading ->
                        R.string.library_cancel_download to onCancelDownload

                    episode.audioUrl != null -> R.string.common_download to onDownload

                    else -> null
                }
                action?.let { (label, run) ->
                    DropdownMenuItem(text = { Text(stringResource(label)) }, onClick = {
                        menuOpen = false
                        run()
                    })
                }
                val queued = episode.queuePosition != null
                if (queued || (progress != EpisodeProgress.Played && episode.audioUrl != null)) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                stringResource(
                                    if (queued) {
                                        R.string.library_remove_from_up_next
                                    } else {
                                        R.string.library_add_to_up_next
                                    },
                                ),
                            )
                        },
                        onClick = {
                            menuOpen = false
                            onSetQueued(!queued)
                        },
                    )
                }
                if (progress != EpisodeProgress.Played && episode.audioUrl != null) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.library_play_next)) }, onClick = {
                        menuOpen = false
                        onPlayNext()
                    })
                }
                val played = progress == EpisodeProgress.Played
                DropdownMenuItem(
                    text = {
                        Text(
                            stringResource(
                                if (played) R.string.library_mark_unplayed else R.string.library_mark_played,
                            ),
                        )
                    },
                    onClick = {
                        menuOpen = false
                        onSetPlayed(!played)
                    },
                )
            }
        }
    }
}
