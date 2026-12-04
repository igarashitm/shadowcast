package io.github.igarashitm.shadowcast.ui

import android.app.Application
import android.net.Uri
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.igarashitm.shadowcast.R
import io.github.igarashitm.shadowcast.container
import io.github.igarashitm.shadowcast.data.Episode
import io.github.igarashitm.shadowcast.data.EpisodeFilter
import io.github.igarashitm.shadowcast.data.EpisodeListing
import io.github.igarashitm.shadowcast.data.EpisodeSort
import io.github.igarashitm.shadowcast.data.FetchedFeed
import io.github.igarashitm.shadowcast.data.LibraryPage
import io.github.igarashitm.shadowcast.data.PodcastOrder
import io.github.igarashitm.shadowcast.data.PodcastSort
import io.github.igarashitm.shadowcast.data.QueueMode
import io.github.igarashitm.shadowcast.data.Retranscribe
import io.github.igarashitm.shadowcast.data.db.PodcastEntity
import io.github.igarashitm.shadowcast.data.db.PodcastWithCount
import io.github.igarashitm.shadowcast.data.retranscribeCandidate
import io.github.igarashitm.shadowcast.debug.DebugLog
import io.github.igarashitm.shadowcast.download.NotificationPermission
import io.github.igarashitm.shadowcast.feed.AppleCharts
import io.github.igarashitm.shadowcast.feed.Chapter
import io.github.igarashitm.shadowcast.feed.ChartPage
import io.github.igarashitm.shadowcast.feed.Directory
import io.github.igarashitm.shadowcast.feed.FeedError
import io.github.igarashitm.shadowcast.feed.FeedException
import io.github.igarashitm.shadowcast.feed.FeedUrls
import io.github.igarashitm.shadowcast.feed.LanguageGuess
import io.github.igarashitm.shadowcast.feed.OpmlFeed
import io.github.igarashitm.shadowcast.feed.OpmlParser
import io.github.igarashitm.shadowcast.feed.OpmlWriter
import io.github.igarashitm.shadowcast.feed.PodcastPreview
import io.github.igarashitm.shadowcast.feed.SearchAsYouType
import io.github.igarashitm.shadowcast.feed.SearchError
import io.github.igarashitm.shadowcast.feed.SearchException
import io.github.igarashitm.shadowcast.feed.SearchMerge
import io.github.igarashitm.shadowcast.feed.SearchPage
import io.github.igarashitm.shadowcast.feed.SearchResult
import io.github.igarashitm.shadowcast.feed.ShowFilters
import io.github.igarashitm.shadowcast.feed.WordCompletion
import io.github.igarashitm.shadowcast.transcript.CommonWords
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * The open Add podcast dialog: the search [page] with its filters (shown before the first search
 * too), whether a search or a subscription is running, and what went wrong last. A failed search
 * keeps the previous results on screen with the [message].
 */
data class AddPodcastState(
    val page: SearchPage,
    val searching: Boolean = false,
    val subscribing: Boolean = false,
    val message: UiText? = null,
    /** Directories whose part of the last search failed; the others' results are shown. */
    val failedDirectories: List<Directory> = emptyList(),
    /** A search result's page before subscribing, on top of the results; null shows the results. */
    val preview: PreviewState? = null,
)

/**
 * The preview of [result]'s feed: loading until [preview] or [error] arrives. [subscribedId] is
 * set when the podcast is already subscribed, so the page offers Open instead of Subscribe.
 */
data class PreviewState(
    val result: SearchResult,
    val preview: PodcastPreview? = null,
    val error: UiText? = null,
    val subscribedId: Long? = null,
)

sealed interface ImportState {
    data object Idle : ImportState
    data class Running(val done: Int, val total: Int) : ImportState

    /** [imported] podcasts can still have their back catalogs marked played. */
    data class Finished(val imported: List<Long>, val skipped: Int, val failed: List<UiText>) : ImportState
    data class Failed(val message: UiText) : ImportState
}

data class PodcastDetail(
    val podcast: PodcastEntity?,
    val episodes: List<Episode>,
    val refreshing: Boolean,
    val message: UiText?,
    /** Just subscribed: offer to mark the back catalog as played. */
    val offerMarkOlderPlayed: Boolean = false,
    /** Downloaded episodes whose on-device transcript can be made again ([Retranscribe]). */
    val retranscribable: List<String> = emptyList(),
    /** The feed links publisher transcripts (`<podcast:transcript>`, timed or not) on some episodes (#21, #57). */
    val hasTranscripts: Boolean = false,
    val filter: EpisodeFilter = EpisodeFilter.All,
    /** [episodes] as the page lists them: [filter]ed and in the podcast's saved order ([EpisodeListing]). */
    val shown: List<Episode> = episodes,
)

sealed interface ChaptersState {
    data object Loading : ChaptersState
    data class Loaded(val chapters: List<Chapter>) : ChaptersState
    data object Failed : ChaptersState
}

/** Subscriptions: the podcast list, adding a feed, and each podcast's episodes. */
class PodcastsViewModel(app: Application) : AndroidViewModel(app) {
    private val repository = app.container.podcasts
    private val episodeStore = app.container.episodes
    private val downloads = app.container.downloads
    private val sync = app.container.sync
    private val chapters = app.container.chapters
    private val directories = app.container.directories
    private val charts = app.container.charts
    private val languageIdentifier = app.container.languageIdentifier

    /** Language guesses by feed URL, kept while the app runs so repeated searches don't identify again. */
    private val languageGuesses = HashMap<String, String?>()

    /** The Up Next queue, in play order. */
    val queue: StateFlow<List<Episode>> =
        episodeStore.observeQueue().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _import = MutableStateFlow<ImportState>(ImportState.Idle)
    val import: StateFlow<ImportState> = _import.asStateFlow()

    private val _refreshingAll = MutableStateFlow(false)

    /** Pull-to-refresh of all subscriptions in progress. */
    val refreshingAll: StateFlow<Boolean> = _refreshingAll.asStateFlow()

    val podcasts: StateFlow<List<PodcastWithCount>> =
        repository.observePodcasts().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** The Podcasts tab: subscriptions with the filters the user chose, kept in settings across restarts. */
    val library: StateFlow<LibraryPage> = combine(podcasts, app.container.settings.settings) { list, settings ->
        val order = PodcastOrder.entries.firstOrNull { it.name == settings.podcastOrder } ?: PodcastOrder.Title
        LibraryPage(
            list,
            settings.libraryFilters,
            settings.studyLanguage,
            PodcastSort(order, settings.podcastAscending),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryPage(emptyList(), ShowFilters(), "en"))

    fun setPodcastSort(sort: PodcastSort) {
        getApplication<Application>().container.settings.update {
            it.copy(podcastOrder = sort.order.name, podcastAscending = sort.ascending)
        }
    }

    fun setLibraryFilters(filters: ShowFilters) {
        getApplication<Application>().container.settings.update { it.withLibraryFilters(filters) }
    }

    private val _openPodcast = MutableStateFlow<Long?>(null)

    /** The podcast whose page is showing, if any. Kept here so it survives rotation. */
    val openPodcast: StateFlow<Long?> = _openPodcast.asStateFlow()

    private val _openEpisode = MutableStateFlow<String?>(null)

    /** The open podcast page's episode filter; every opening starts from All. */
    private val episodeFilter = MutableStateFlow(EpisodeFilter.All)

    /** The episode whose page is showing on top of its podcast, if any. */
    val openEpisode: StateFlow<String?> = _openEpisode.asStateFlow()

    private val refreshing = MutableStateFlow<Set<Long>>(emptySet())
    private val messages = MutableStateFlow<Map<Long, UiText>>(emptyMap())
    private val catalogOffers = MutableStateFlow<Set<Long>>(emptySet())
    private var addJob: Job? = null

    private val _add = MutableStateFlow<AddPodcastState?>(null)

    /** The Add podcast dialog, or null while it's closed. */
    val add: StateFlow<AddPodcastState?> = _add.asStateFlow()

    /** The dialog's text as typed, searched as you type ([SearchAsYouType]). */
    private val searchInput = MutableStateFlow("")

    /** Every directory's answer by trimmed query while the app runs, so going back to a query doesn't search again. */
    private val searchCache = HashMap<String, Map<Directory, List<SearchResult>>>()
    private var searchJob: Job? = null
    private var previewJob: Job? = null

    /** The feed fetched for the open preview, which subscribing to it reuses. */
    private var previewFeed: FetchedFeed? = null

    init {
        viewModelScope.launch {
            SearchAsYouType.queries(searchInput).collect { query -> if (_add.value != null) runSearch(query) }
        }
        viewModelScope.launch {
            searchInput.map(SearchAsYouType::looksLikeAddress).distinctUntilChanged().collect { address ->
                if (address) quietSearch()
            }
        }
    }

    fun startAdd() {
        val study = getApplication<Application>().container.settings.current.studyLanguage
        searchInput.value = ""
        _add.value = AddPodcastState(
            SearchPage(
                query = "",
                results = emptyList(),
                languages = emptyMap(),
                filters = ShowFilters(language = study),
                studyLanguage = study,
                nowMs = System.currentTimeMillis(),
            ),
        )
    }

    fun subscribe(address: String) {
        addJob?.cancel()
        searchJob?.cancel()
        _add.update { it?.copy(searching = false, subscribing = true, message = null) }
        val fetched = previewFeed
        addJob = viewModelScope.launch {
            val failure = try {
                val podcastId = repository.subscribe(address, fetched)
                if (repository.unplayedCount(podcastId) > KEEP_NEWEST) {
                    catalogOffers.update { it + podcastId }
                } else {
                    sync.applyAutoDownloads()
                }
                _add.value = null
                openPodcast(podcastId)
                getApplication<Application>().container.deviceSync.request("subscribed")
                return@launch
            } catch (e: CancellationException) {
                throw e
            } catch (e: FeedException) {
                DebugLog.w("Podcasts", "Subscribe failed for ${FeedUrls.forLog(address)}: ${e.message}")
                e.reason.toUiText()
            } catch (e: Exception) {
                DebugLog.e("Podcasts", "Subscribe failed for ${FeedUrls.forLog(address)}", e)
                UiText.of(R.string.library_add_failed, e.javaClass.simpleName)
            }
            _add.update { it?.copy(subscribing = false, message = failure) }
        }
    }

    /** The dialog's text changed; it is searched once typing pauses. */
    fun setSearchInput(text: String) {
        searchInput.value = text
    }

    /** Enter on search words: searches right away instead of waiting for typing to pause. */
    fun search(query: String) {
        query.trim().takeIf { it.isNotEmpty() && !SearchAsYouType.looksLikeAddress(it) }?.let(::runSearch)
    }

    /**
     * The text turned into a feed address (#81): stops a search in flight and clears its results,
     * so nothing more of the address goes to the directories and the dialog waits for Subscribe.
     */
    private fun quietSearch() {
        searchJob?.cancel()
        _add.update {
            it?.copy(
                searching = false,
                message = null,
                failedDirectories = emptyList(),
                page = it.page.copy(query = "", results = emptyList(), chart = null, detecting = false),
            )
        }
    }

    /**
     * Searches the podcast directory for [query], replacing the search in flight, or shows the
     * cached results. The results on screen stay until the new ones arrive, and stay with a
     * message if the search fails.
     */
    private fun runSearch(query: String) {
        if (SearchAsYouType.looksLikeAddress(query)) return
        searchJob?.cancel()
        val disabled = getApplication<Application>().container.settings.current.disabledDirectories
        val enabled = directories.filter { it.directory.name !in disabled }
        val cached = searchCache[query]?.filterKeys { d -> enabled.any { it.directory == d } }
        if (enabled.isEmpty()) {
            _add.update { it?.copy(searching = false, message = UiText.of(R.string.library_search_no_directories)) }
            return
        }
        searchJob = viewModelScope.launch {
            if (cached != null && cached.size == enabled.size) {
                val results = showAnswers(query, cached, failed = emptyList(), searching = false)
                identifyLanguages(results)
                return@launch
            }
            _add.update { it?.copy(searching = true) }
            DebugLog.i("Podcasts", "Searching ${enabled.joinToString { it.directory.displayName }} for \"$query\"")
            val appleQuery = if (enabled.any { it.directory == Directory.Apple }) completion().complete(query) else null
            if (appleQuery != null) DebugLog.i("Podcasts", "Search \"$query\" → Apple \"$appleQuery\"")
            val answers = LinkedHashMap<Directory, List<SearchResult>>()
            val failed = LinkedHashMap<Directory, SearchError?>()
            coroutineScope {
                for (directory in enabled) {
                    launch {
                        try {
                            val asked = if (directory.directory == Directory.Apple) appleQuery ?: query else query
                            answers[directory.directory] = directory.search(asked)
                            showAnswers(query, answers, failed.keys.toList(), searching = true)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            DebugLog.w("Podcasts", "${directory.directory.displayName} search for \"$query\" failed", e)
                            failed[directory.directory] = (e as? SearchException)?.reason
                        }
                    }
                }
            }
            DebugLog.i(
                "Podcasts",
                "Search \"$query\": " + answers.entries.joinToString { (d, r) -> "${d.displayName} ${r.size}" } +
                    failed.keys.joinToString("") { ", ${it.displayName} failed" },
            )
            if (answers.isEmpty()) {
                val message = failed.values.firstNotNullOfOrNull { it }?.toUiText()
                    ?: UiText.of(R.string.library_search_failed)
                _add.update { it?.copy(searching = false, message = message) }
                return@launch
            }
            if (failed.isEmpty()) searchCache[query] = answers.toMap()
            val results = showAnswers(query, answers, failed.keys.toList(), searching = false)
            identifyLanguages(results)
        }
    }

    /** The completion for Apple's half-typed last words, with the words it was built from. */
    private var wordCompletion: Pair<String, WordCompletion>? = null

    /**
     * Apple's last-word completion ([WordCompletion]), built once per word source: the installed
     * English dictionary pack's headwords, else the bundled common-words list.
     */
    private suspend fun completion(): WordCompletion {
        val dictionaries = getApplication<Application>().container.dictionaries
        val source = if (ENGLISH_PACK in dictionaries.installed()) ENGLISH_PACK else COMMON_WORDS
        wordCompletion?.takeIf { it.first == source }?.let { return it.second }
        val built = withContext(Dispatchers.Default) {
            val words = (if (source == ENGLISH_PACK) dictionaries.headwords(ENGLISH_PACK) else null)
                ?: CommonWords.load(getApplication())
            WordCompletion(words)
        }
        wordCompletion = source to built
        return built
    }

    /** Shows the merged [answers] so far ([SearchMerge]); returns the results shown. */
    private fun showAnswers(
        query: String,
        answers: Map<Directory, List<SearchResult>>,
        failed: List<Directory>,
        searching: Boolean,
    ): List<SearchResult> {
        val results = SearchMerge.merge(answers)
        _add.update { state ->
            state?.copy(
                searching = searching,
                message = null,
                failedDirectories = failed,
                page = state.page.copy(
                    query = query,
                    results = results,
                    chart = null,
                    languages = languageGuesses.filterKeys { key -> results.any { it.feedUrl == key } },
                    nowMs = System.currentTimeMillis(),
                    detecting = results.any { it.language == null && it.feedUrl !in languageGuesses },
                ),
            )
        }
        return results
    }

    /** Guesses each new result's language on the device and shows the guesses as they come. */
    private suspend fun identifyLanguages(results: List<SearchResult>) {
        for (result in results.filter { it.language == null && it.feedUrl !in languageGuesses }) {
            val guess = try {
                LanguageGuess.of(languageIdentifier.candidates(LanguageGuess.textOf(result)))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DebugLog.w("Podcasts", "Language identification failed for \"${result.title}\"", e)
                null
            }
            languageGuesses[result.feedUrl] = guess
            updatePage { it.copy(languages = it.languages + (result.feedUrl to guess)) }
        }
        updatePage { it.copy(detecting = false) }
    }

    /**
     * Changes the search filters, which apply to the results on screen and to the next searches.
     * With nothing typed, choosing a category shows its top chart (#53), and clearing it goes back
     * to an empty page.
     */
    fun setSearchFilters(filters: ShowFilters) {
        val page = _add.value?.page
        updatePage { it.copy(filters = filters) }
        if (page == null || searchInput.value.isNotBlank() || page.query.isNotEmpty()) return
        val category = filters.category
        when {
            category != null && category != page.chart?.category -> runChart(category)

            category == null && page.chart != null -> {
                searchJob?.cancel()
                _add.update {
                    it?.copy(
                        searching = false,
                        message = null,
                        page = it.page.copy(results = emptyList(), chart = null),
                    )
                }
            }
        }
    }

    /** Charts by country and category while the app runs; Apple updates them about daily. */
    private val chartCache = HashMap<ChartPage, List<SearchResult>>()

    /** The chart country: Settings › Charts region, else the study language's ([AppleCharts.countryFor]). */
    private fun chartCountry(): String {
        val settings = getApplication<Application>().container.settings.current
        return settings.chartsRegion.ifEmpty { AppleCharts.countryFor(settings.studyLanguage) }
    }

    private fun runChart(category: String) {
        searchJob?.cancel()
        val which = ChartPage(category, chartCountry())
        searchJob = viewModelScope.launch {
            val results = chartCache[which] ?: try {
                _add.update { it?.copy(searching = true, message = null) }
                DebugLog.i("Podcasts", "Top chart: $category in ${which.country}")
                charts.top(category, which.country).also { chartCache[which] = it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DebugLog.w("Podcasts", "Top chart for $category in ${which.country} failed", e)
                val reason = (e as? SearchException)?.reason?.toUiText()
                _add.update {
                    it?.copy(
                        searching = false,
                        message = reason ?: UiText.of(R.string.library_chart_failed),
                        page = it.page.copy(results = emptyList(), chart = null),
                    )
                }
                return@launch
            }
            _add.update { state ->
                state?.copy(
                    searching = false,
                    message = null,
                    failedDirectories = emptyList(),
                    page = state.page.copy(
                        query = "",
                        results = results,
                        chart = which,
                        languages = languageGuesses.filterKeys { key -> results.any { it.feedUrl == key } },
                        nowMs = System.currentTimeMillis(),
                        detecting = results.any { it.feedUrl !in languageGuesses },
                    ),
                )
            }
            identifyLanguages(results)
        }
    }

    private fun updatePage(change: (SearchPage) -> SearchPage) {
        _add.update { state -> state?.copy(page = change(state.page)) }
    }

    /**
     * Shows [result]'s page before subscribing: its feed is fetched and parsed but not saved, and
     * the results, query and filters wait underneath for Back.
     */
    fun openPreview(result: SearchResult) {
        previewJob?.cancel()
        previewFeed = null
        _add.update { it?.copy(preview = PreviewState(result), message = null) }
        previewJob = viewModelScope.launch {
            val subscribed = repository.subscribedId(result.feedUrl)
            _add.update { it?.copy(preview = it.preview?.copy(subscribedId = subscribed)) }
            val next = try {
                val fetched = repository.fetchForPreview(result.feedUrl)
                previewFeed = fetched
                PreviewState(
                    result,
                    PodcastPreview.of(fetched.result.feed),
                    subscribedId = subscribed ?: repository.subscribedId(fetched.url, fetched.result.movedTo),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: FeedException) {
                DebugLog.w("Podcasts", "Preview failed for ${FeedUrls.forLog(result.feedUrl)}: ${e.message}")
                PreviewState(result, error = e.reason.toUiText(), subscribedId = subscribed)
            } catch (e: Exception) {
                DebugLog.e("Podcasts", "Preview failed for ${FeedUrls.forLog(result.feedUrl)}", e)
                PreviewState(
                    result,
                    error = UiText.of(R.string.library_add_failed, e.javaClass.simpleName),
                    subscribedId = subscribed,
                )
            }
            _add.update { state -> state?.takeIf { it.preview?.result == result }?.copy(preview = next) ?: state }
        }
    }

    /** Back from a preview to the search results as they were. */
    fun closePreview() {
        previewJob?.cancel()
        previewFeed = null
        _add.update { it?.copy(preview = null, subscribing = false) }
    }

    /** Opens an already subscribed podcast from its preview. */
    fun openSubscribed(podcastId: Long) {
        cancelAdd()
        openPodcast(podcastId)
    }

    /** Closes the dialog, stopping a search or subscription in progress. */
    fun cancelAdd() {
        addJob?.cancel()
        searchJob?.cancel()
        previewJob?.cancel()
        previewFeed = null
        searchInput.value = ""
        _add.value = null
    }

    fun openPodcast(podcastId: Long) {
        episodeFilter.value = EpisodeFilter.All
        _openPodcast.value = podcastId
    }

    fun setEpisodeFilter(filter: EpisodeFilter) {
        episodeFilter.value = filter
    }

    fun setEpisodeSort(podcastId: Long, sort: EpisodeSort) {
        viewModelScope.launch { repository.setEpisodeSort(podcastId, sort) }
    }

    fun closePodcast() {
        _openEpisode.value = null
        _openPodcast.value = null
    }

    fun openEpisodePage(episode: Episode) {
        _openEpisode.value = episode.id
    }

    fun closeEpisodePage() {
        _openEpisode.value = null
    }

    /** Loads an episode's chapters file once per call; failures only hide the chapter list. */
    fun chapters(url: String): Flow<ChaptersState> = flow {
        emit(ChaptersState.Loading)
        val state = try {
            ChaptersState.Loaded(chapters.load(url))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DebugLog.w("Podcasts", "Chapters from ${FeedUrls.forLog(url)} failed", e)
            ChaptersState.Failed
        }
        emit(state)
    }

    fun detail(podcastId: Long): Flow<PodcastDetail> = combine(
        repository.observePodcast(podcastId),
        repository.observeEpisodes(podcastId),
        refreshing,
        messages,
        catalogOffers,
    ) { podcast, episodes, busy, msgs, offers ->
        PodcastDetail(
            podcast = podcast,
            episodes = episodes,
            refreshing = podcastId in busy,
            message = msgs[podcastId],
            offerMarkOlderPlayed = podcastId in offers && episodes.count { it.playedAt == null } > KEEP_NEWEST,
            retranscribable = Retranscribe.eligible(episodes.map { it.retranscribeCandidate() }),
            hasTranscripts = episodes.any { it.transcriptUrl != null || it.textTranscriptUrl != null },
        )
    }.combine(episodeFilter) { detail, filter ->
        val sort = detail.podcast?.episodeSort ?: EpisodeSort.NewestFirst
        detail.copy(filter = filter, shown = EpisodeListing.of(detail.episodes, filter, sort))
    }

    /** Marks all but the newest episode played, so only new episodes count as unplayed. */
    fun markOlderPlayed(podcastId: Long, keep: Int = KEEP_NEWEST) {
        catalogOffers.update { it - podcastId }
        viewModelScope.launch {
            val marked = repository.markOlderPlayed(podcastId, keep)
            DebugLog.i("Podcasts", "Marked $marked older episodes of $podcastId played")
            sync.applyAutoDownloads()
        }
    }

    fun dismissMarkOlderPlayed(podcastId: Long) {
        catalogOffers.update { it - podcastId }
        viewModelScope.launch { sync.applyAutoDownloads() }
    }

    fun setAutoDownload(podcastId: Long, autoDownload: Boolean, keepLatest: Int) {
        viewModelScope.launch {
            repository.setAutoDownload(podcastId, autoDownload, keepLatest)
            sync.applyAutoDownloads()
        }
    }

    /** Subscribes to every feed in an OPML export, a few at a time, skipping existing subscriptions. */
    private val _exportMessage = MutableStateFlow<UiText?>(null)

    /** The outcome of the last OPML export, shown in Settings. */
    val exportMessage: StateFlow<UiText?> = _exportMessage.asStateFlow()

    /** Writes every subscription to [uri] as OPML, for backup or moving to another app. */
    fun exportOpml(uri: Uri) {
        viewModelScope.launch {
            _exportMessage.value = try {
                val feeds = repository.observePodcasts().first().map { OpmlFeed(it.podcast.title, it.podcast.feedUrl) }
                val written = withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openOutputStream(uri, "wt")
                        ?.use { it.write(OpmlWriter.write(feeds).toByteArray()) } != null
                }
                if (written) {
                    DebugLog.i("Podcasts", "Exported ${feeds.size} feeds as OPML")
                    UiText.plural(R.plurals.library_export_done, feeds.size)
                } else {
                    DebugLog.w("Podcasts", "OPML export failed: no stream for $uri")
                    UiText.of(R.string.library_export_failed, UiText.of(R.string.library_file_unopenable))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DebugLog.w("Podcasts", "OPML export failed", e)
                UiText.of(R.string.library_export_failed, e.message ?: e.javaClass.simpleName)
            }
        }
    }

    fun importOpml(uri: Uri) {
        if (_import.value is ImportState.Running) return
        _import.value = ImportState.Running(0, 0)
        viewModelScope.launch {
            val feeds = try {
                withContext(Dispatchers.IO) {
                    val stream = getApplication<Application>().contentResolver.openInputStream(uri)
                        ?: throw FeedException(FeedError.FileUnreadable)
                    stream.use { OpmlParser().parse(it) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DebugLog.w("Podcasts", "OPML import failed: ${e.message}")
                _import.value = ImportState.Failed(
                    (e as? FeedException)?.reason?.toUiText() ?: UiText.of(R.string.library_import_unreadable),
                )
                return@launch
            }
            DebugLog.i("Podcasts", "Importing ${feeds.size} feeds from OPML")
            val imported = mutableListOf<Long>()
            val failed = mutableListOf<UiText>()
            var skipped = 0
            var done = 0
            val lock = Mutex()
            val limit = Semaphore(IMPORT_PARALLELISM)
            _import.value = ImportState.Running(0, feeds.size)
            coroutineScope {
                for (feed in feeds) {
                    launch {
                        limit.withPermit {
                            val result = try {
                                Result.success(
                                    if (repository.isSubscribed(feed.url)) null else repository.subscribe(feed.url),
                                )
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Result.failure(e)
                            }
                            lock.withLock {
                                result.onSuccess { id -> if (id == null) skipped++ else imported += id }
                                result.onFailure { e ->
                                    failed +=
                                        UiText.of(
                                            R.string.library_import_failed_line,
                                            feed.title ?: feed.url,
                                            reasonOf(e),
                                        )
                                }
                                done++
                                _import.value = ImportState.Running(done, feeds.size)
                            }
                        }
                    }
                }
            }
            DebugLog.i(
                "Podcasts",
                "OPML import: ${imported.size} added, $skipped already subscribed, ${failed.size} failed",
            )
            _import.value = ImportState.Finished(imported, skipped, failed)
        }
    }

    /** Ends the import; optionally marks the imported back catalogs played first. */
    fun finishImport(markOlderPlayed: Boolean) {
        val finished = _import.value as? ImportState.Finished
        _import.value = ImportState.Idle
        viewModelScope.launch {
            if (markOlderPlayed && finished != null) {
                for (id in finished.imported) repository.markOlderPlayed(id, KEEP_NEWEST)
            }
            sync.applyAutoDownloads()
        }
    }

    fun refreshAll() {
        if (_refreshingAll.value) return
        _refreshingAll.value = true
        viewModelScope.launch {
            try {
                sync.refreshAll()
            } finally {
                _refreshingAll.value = false
            }
        }
    }

    /** Queues [ids] to be transcribed again in the background, newest first as listed. */
    fun retranscribe(ids: List<String>) {
        getApplication<Application>().container.retranscribe.update { it.add(ids) }
        DebugLog.i("Transcription", "Queued ${ids.size} episodes to re-transcribe")
    }

    fun cancelRetranscription() {
        getApplication<Application>().container.retranscribe.update { it.cancel() }
        DebugLog.i("Transcription", "Cancelled the re-transcription queue")
    }

    fun download(episode: Episode) {
        viewModelScope.launch { downloads.download(episode.id) }
    }

    /**
     * True when the notification permission should be asked for now, with the first download the
     * user starts ([NotificationPermission]); remembers that it was, so it is asked only once.
     */
    fun takeNotificationPermissionAsk(granted: Boolean): Boolean {
        val settings = getApplication<Application>().container.settings
        val ask = NotificationPermission.shouldAsk(
            Build.VERSION.SDK_INT,
            granted,
            settings.current.askedNotificationPermission,
        )
        if (ask) settings.update { it.copy(askedNotificationPermission = true) }
        return ask
    }

    fun cancelDownload(episode: Episode) {
        viewModelScope.launch { downloads.cancel(episode.id) }
    }

    fun deleteDownload(episode: Episode) {
        viewModelScope.launch { downloads.delete(episode.id) }
    }

    fun enqueue(episode: Episode) {
        viewModelScope.launch { episodeStore.enqueue(episode.id) }
    }

    fun dequeue(episode: Episode) {
        viewModelScope.launch { episodeStore.dequeue(episode.id) }
    }

    fun moveInQueue(episode: Episode, toIndex: Int) {
        viewModelScope.launch { episodeStore.moveInQueue(episode.id, toIndex) }
    }

    /** Queues [episode] right after [currentId], the episode in the player (or first). */
    fun playNext(episode: Episode, currentId: String?) {
        viewModelScope.launch { episodeStore.playNext(episode.id, currentId) }
    }

    fun playLast(episode: Episode) {
        viewModelScope.launch { episodeStore.playLast(episode.id) }
    }

    fun setQueueMode(podcastId: Long, mode: QueueMode) {
        viewModelScope.launch { repository.setQueueMode(podcastId, mode) }
    }

    /** Sets the spoken language of [podcastId]'s episodes (#59), or follows its feed again with null. */
    fun setLanguage(podcastId: Long, language: String?) {
        viewModelScope.launch {
            repository.setLanguage(podcastId, language)
            DebugLog.i("Library", "Podcast $podcastId language set to ${language ?: "the feed's"}")
        }
    }

    fun setPlayed(episode: Episode, played: Boolean) {
        viewModelScope.launch { episodeStore.setPlayed(episode.id, played) }
    }

    fun refresh(podcastId: Long) {
        if (podcastId in refreshing.value) return
        refreshing.update { it + podcastId }
        messages.update { it - podcastId }
        viewModelScope.launch {
            val message = try {
                val added = repository.refresh(podcastId)
                sync.applyAutoDownloads()
                added.takeIf { it > 0 }?.let { UiText.plural(R.plurals.library_new_episodes, it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DebugLog.w("Podcasts", "Refresh failed for $podcastId: ${e.message}")
                (e as? FeedException)?.reason?.toUiText()
                    ?: UiText.of(R.string.library_refresh_failed, e.javaClass.simpleName)
            }
            refreshing.update { it - podcastId }
            message?.let { m -> messages.update { it + (podcastId to m) } }
        }
    }

    fun dismissMessage(podcastId: Long) = messages.update { it - podcastId }

    fun unsubscribe(podcastId: Long) {
        if (_openPodcast.value == podcastId) _openPodcast.value = null
        getApplication<Application>().container.appScope.launch {
            try {
                repository.unsubscribe(podcastId)
                getApplication<Application>().container.deviceSync.request("unsubscribed")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DebugLog.e("Podcasts", "Unsubscribing podcast $podcastId failed", e)
            }
        }
    }

    /** Why one feed of an import couldn't be added: our own words for feed errors, else the system's. */
    private fun reasonOf(e: Throwable): UiText = when (e) {
        is FeedException -> e.reason.toUiText()
        else -> UiText.Raw(e.message ?: e.javaClass.simpleName)
    }

    private companion object {
        const val ENGLISH_PACK = "en-en"
        const val COMMON_WORDS = "common-words"
        const val KEEP_NEWEST = 1
        const val IMPORT_PARALLELISM = 4
    }
}
