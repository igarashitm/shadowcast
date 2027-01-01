package io.github.igarashitm.shadowcast.ui

import android.Manifest
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.igarashitm.shadowcast.data.Episode
import io.github.igarashitm.shadowcast.debug.DebugLog
import io.github.igarashitm.shadowcast.lookup.GeminiStyle
import io.github.igarashitm.shadowcast.lookup.QuestionStyle
import io.github.igarashitm.shadowcast.lookup.SensePickSetting
import io.github.igarashitm.shadowcast.sync.SyncError
import kotlinx.coroutines.flow.flowOf

/** The navigation bar (or a desktop-mode taskbar), which the mini player pads for the screen above it. */
private val BottomBars: WindowInsets
    @Composable get() = WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)

/**
 * Screens: the library (podcasts, Up Next, recent episodes; a podcast's page shows in its tab), the full player, and
 * settings or the Debug page on top of any of them. A mini player below the other screens shows the
 * episode playing, or the one play would resume, whenever something can play.
 */
@Composable
fun ShadowcastApp(
    vm: ShadowcastViewModel = viewModel(),
    podcastsVm: PodcastsViewModel = viewModel(),
    settingsVm: SettingsViewModel = viewModel(),
    benchmarkVm: BenchmarkViewModel = viewModel(),
    llmBenchmarkVm: LlmBenchmarkViewModel = viewModel(),
    translationBenchmarkVm: TranslationBenchmarkViewModel = viewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val miniPlayer by vm.miniPlayer.collectAsStateWithLifecycle()
    val library by vm.library.collectAsStateWithLifecycle()
    val podcasts by podcastsVm.podcasts.collectAsStateWithLifecycle()
    val podcastLibrary by podcastsVm.library.collectAsStateWithLifecycle()
    val queue by podcastsVm.queue.collectAsStateWithLifecycle()
    val addPodcast by podcastsVm.add.collectAsStateWithLifecycle()
    val import by podcastsVm.import.collectAsStateWithLifecycle()
    val openPodcast by podcastsVm.openPodcast.collectAsStateWithLifecycle()
    val openEpisodePage by podcastsVm.openEpisode.collectAsStateWithLifecycle()
    val refreshingPodcasts by podcastsVm.refreshingAll.collectAsStateWithLifecycle()
    val settings by settingsVm.settings.collectAsStateWithLifecycle()
    val syncStatus by settingsVm.syncStatus.collectAsStateWithLifecycle()
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showDebug by rememberSaveable { mutableStateOf(false) }
    var libraryTab by rememberSaveable { mutableStateOf(LibraryTab.Podcasts) }
    val transcribingAhead by vm.transcribingAhead.collectAsStateWithLifecycle()
    val retranscriptionStatus by vm.retranscription.collectAsStateWithLifecycle()
    val benchmarkState by benchmarkVm.state.collectAsStateWithLifecycle()
    val llmBenchmarkState by llmBenchmarkVm.state.collectAsStateWithLifecycle()
    val translationBenchmarkState by translationBenchmarkVm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val debuggable = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        DebugLog.i("Downloads", "Notification permission ${if (it) "granted" else "denied"}")
    }
    val startDownload = { episode: Episode ->
        val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            podcastsVm.takeNotificationPermissionAsk(granted)
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        podcastsVm.download(episode)
    }
    LifecycleStartEffect(vm) {
        vm.setForeground(true)
        onStopOrDispose { vm.setForeground(false) }
    }
    val podcastId = openPodcast
    val fullPlayer = state.episode != null && state.expanded

    val debugScreen = showDebug && settings.debugMenu
    val onShowDebug = { showDebug = true }.takeIf { settings.debugMenu }
    val miniPick = miniPlayer.takeIf { !fullPlayer && !debugScreen && !showSettings }
    val showMiniPlayer = miniPick != null
    val podcastDetail: (@Composable () -> Unit)? = podcastId?.let {
        {
            val detail by remember(podcastId) { podcastsVm.detail(podcastId) }
                .collectAsStateWithLifecycle(
                    PodcastDetail(null, emptyList(), refreshing = false, message = null),
                )
            val episodePage = openEpisodePage?.let { id -> detail.episodes.firstOrNull { it.id == id } }
            if (episodePage != null) {
                val chaptersUrl = episodePage.chaptersUrl
                val chapters by remember(chaptersUrl) {
                    chaptersUrl?.let { podcastsVm.chapters(it) } ?: flowOf(null)
                }.collectAsStateWithLifecycle(null)
                BackHandler { podcastsVm.closeEpisodePage() }
                EpisodeScreen(
                    episode = episodePage,
                    podcastTitle = detail.podcast?.title.orEmpty(),
                    chapters = chapters,
                    onBack = podcastsVm::closeEpisodePage,
                    onPlay = { vm.openEpisode(episodePage) },
                    onPlayFrom = { ms -> vm.playEpisodeFrom(episodePage, ms) },
                    onDownload = { startDownload(episodePage) },
                    onCancelDownload = { podcastsVm.cancelDownload(episodePage) },
                    onSetQueued = { queued ->
                        if (queued) podcastsVm.enqueue(episodePage) else podcastsVm.dequeue(episodePage)
                    },
                )
            } else {
                BackHandler { podcastsVm.closePodcast() }
                PodcastScreen(
                    detail = detail,
                    onBack = podcastsVm::closePodcast,
                    onRefresh = { podcastsVm.refresh(podcastId) },
                    onUnsubscribe = { podcastsVm.unsubscribe(podcastId) },
                    onOpenEpisode = vm::openEpisode,
                    onShowEpisode = podcastsVm::openEpisodePage,
                    onSetPlayed = podcastsVm::setPlayed,
                    onDownload = startDownload,
                    onCancelDownload = podcastsVm::cancelDownload,
                    onDeleteDownload = podcastsVm::deleteDownload,
                    onSetQueued = { episode, queued ->
                        if (queued) podcastsVm.enqueue(episode) else podcastsVm.dequeue(episode)
                    },
                    onMarkAllPlayed = { podcastsVm.markOlderPlayed(podcastId, keep = 0) },
                    onSetAutoDownload = { on, keep -> podcastsVm.setAutoDownload(podcastId, on, keep) },
                    onSetQueueMode = { mode -> podcastsVm.setQueueMode(podcastId, mode) },
                    onSetLanguage = { language -> podcastsVm.setLanguage(podcastId, language) },
                    onPlayNext = { episode -> podcastsVm.playNext(episode, state.episode?.id) },
                    onMarkOlderPlayed = { podcastsVm.markOlderPlayed(podcastId) },
                    onDismissMarkOlderPlayed = { podcastsVm.dismissMarkOlderPlayed(podcastId) },
                    onDismissMessage = { podcastsVm.dismissMessage(podcastId) },
                    retranscription = Retranscription(
                        status = retranscriptionStatus,
                        onStart = podcastsVm::retranscribe,
                        onCancel = podcastsVm::cancelRetranscription,
                    ),
                    onEpisodeFilter = podcastsVm::setEpisodeFilter,
                    onEpisodeSort = { sort -> podcastsVm.setEpisodeSort(podcastId, sort) },
                )
            }
        }
    }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).then(if (showMiniPlayer) Modifier.consumeWindowInsets(BottomBars) else Modifier)) {
            when {
                debugScreen -> {
                    BackHandler { showDebug = false }
                    DebugScreen(
                        onBack = { showDebug = false },
                        hasTestPodcast = vm.hasTestPodcast,
                        onOpenTestPodcast = {
                            showDebug = false
                            vm.openTestPodcast()
                        },
                        onTimingReport = vm::timingReport,
                        onSpeakerReport = vm::speakerReport,
                        onTranslationInputReport = vm::translationInputReport,
                        geminiPath = settings.debugGeminiPath,
                        onGeminiPath = { path -> settingsVm.update { it.copy(debugGeminiPath = path) } },
                        answerPath = settings.debugAnswerPath,
                        onAnswerPath = { path -> settingsVm.update { it.copy(debugAnswerPath = path) } },
                        sensePick = SensePickSetting.of(settings.debugSensePick),
                        onSensePick = { pick -> settingsVm.update { it.copy(debugSensePick = pick.name) } },
                        askGemini = AskGeminiDebug(
                            style = GeminiStyle.fromSetting(settings.debugGeminiStyle),
                            onStyle = { style -> settingsVm.update { it.copy(debugGeminiStyle = style.name) } },
                            question = QuestionStyle.fromSetting(settings.debugGeminiQuestion),
                            onQuestion = { question ->
                                settingsVm.update { it.copy(debugGeminiQuestion = question.name) }
                            },
                            pause = settings.debugPauseForGemini,
                            onPause = { on -> settingsVm.update { it.copy(debugPauseForGemini = on) } },
                        ).takeIf { debuggable },
                        slowParakeet = settings.debugSlowParakeet,
                        onSlowParakeet = { on -> settingsVm.update { it.copy(debugSlowParakeet = on) } },
                        centerSpeakers = settings.debugCenterSpeakers,
                        onCenterSpeakers = { on -> settingsVm.update { it.copy(debugCenterSpeakers = on) } },
                        onLoadDictionary = settingsVm::loadDictionary,
                        benchmark = benchmarkState.takeIf { benchmarkVm.available },
                        benchmarkActions = BenchmarkActions(
                            onModel = benchmarkVm::selectModel,
                            onSource = benchmarkVm::selectSource,
                            onMinutes = benchmarkVm::setMinutes,
                            onStartMinutes = benchmarkVm::setStartMinutes,
                            onClips = benchmarkVm::setClips,
                            onLoadReference = benchmarkVm::loadReference,
                            onClearReference = benchmarkVm::clearReference,
                            onSaveDraft = benchmarkVm::saveDraft,
                            onSpeakerReport = benchmarkVm::speakerReport,
                            onMlKit = benchmarkVm::setMlKit,
                            onMlKitAdvanced = benchmarkVm::setMlKitAdvanced,
                            onDownload = benchmarkVm::download,
                            onDelete = benchmarkVm::deleteModel,
                            onRun = benchmarkVm::run,
                            onCancel = benchmarkVm::cancel,
                        ),
                        onOpenBenchmark = benchmarkVm::refresh,
                        llmBenchmark = llmBenchmarkState.takeIf { llmBenchmarkVm.available },
                        llmBenchmarkActions = LlmBenchmarkActions(
                            onModel = llmBenchmarkVm::selectModel,
                            onGpu = llmBenchmarkVm::setGpu,
                            onLanguage = llmBenchmarkVm::setLanguage,
                            onDownload = llmBenchmarkVm::download,
                            onDelete = llmBenchmarkVm::delete,
                            onRun = llmBenchmarkVm::run,
                            onCancel = llmBenchmarkVm::cancel,
                        ),
                        onOpenLlmBenchmark = llmBenchmarkVm::refresh,
                        translationBenchmark = translationBenchmarkState.takeIf { translationBenchmarkVm.available },
                        translationBenchmarkActions = TranslationBenchmarkActions(
                            onVariant = translationBenchmarkVm::toggleVariant,
                            onDirection = translationBenchmarkVm::toggleDirection,
                            onFleursCount = translationBenchmarkVm::setFleursCount,
                            onLookupOnly = translationBenchmarkVm::setLookupOnly,
                            onDownload = translationBenchmarkVm::download,
                            onLoad = translationBenchmarkVm::load,
                            onDelete = translationBenchmarkVm::delete,
                            onRun = translationBenchmarkVm::run,
                            onCancel = translationBenchmarkVm::cancel,
                            onDownloadCat = translationBenchmarkVm::downloadCat,
                            onDeleteCat = translationBenchmarkVm::deleteCat,
                        ),
                        onOpenTranslationBenchmark = translationBenchmarkVm::refresh,
                        sync = syncStatus.takeIf { settings.syncFile.isNotEmpty() },
                    )
                }

                showSettings -> {
                    BackHandler { showSettings = false }
                    val exportMessage by podcastsVm.exportMessage.collectAsStateWithLifecycle()
                    val defaultSpeakerModel by settingsVm.defaultSpeakerModel.collectAsStateWithLifecycle()
                    val customSpeakerModel by settingsVm.customSpeakerModel.collectAsStateWithLifecycle()
                    val transcriptEngines by settingsVm.transcriptEngines.collectAsStateWithLifecycle()
                    val asrModelStates by settingsVm.asrModels.collectAsStateWithLifecycle()
                    val dictionaryStates by settingsVm.dictionaryStates.collectAsStateWithLifecycle()
                    val llmStates by settingsVm.llmStates.collectAsStateWithLifecycle()
                    val dictionaryReleases by settingsVm.dictionaryReleases.collectAsStateWithLifecycle()
                    val dictionaryPackOffers by settingsVm.packOffers.collectAsStateWithLifecycle()
                    val contentLanguages by settingsVm.contentLanguages.collectAsStateWithLifecycle()
                    LaunchedEffect(Unit) { settingsVm.refreshLanguages() }
                    SettingsScreen(
                        settings = settings,
                        onChange = settingsVm::update,
                        onApplyQueueModeToAll = settingsVm::applyQueueModeToAll,
                        exportMessage = exportMessage?.asString(),
                        onExportOpml = podcastsVm::exportOpml,
                        speakerModels = SpeakerModelsState(
                            default = defaultSpeakerModel,
                            custom = customSpeakerModel,
                            onDownload = settingsVm::downloadSpeakerModel,
                            onImport = settingsVm::importSpeakerModel,
                            onRemoveCustom = settingsVm::removeCustomSpeakerModel,
                        ),
                        parakeetModels = ParakeetModelsState(
                            states = asrModelStates,
                            caution = settingsVm.parakeetCaution,
                            onChoose = settingsVm::chooseParakeetModel,
                            onDownload = settingsVm::downloadParakeetModel,
                            onDelete = settingsVm::deleteParakeetModel,
                        ),
                        dictionaries = DictionariesState(
                            states = dictionaryStates,
                            releases = dictionaryReleases,
                            onCheckNow = settingsVm::checkDictionaryUpdates,
                            onDownload = settingsVm::downloadDictionary,
                            onDelete = settingsVm::deleteDictionary,
                            contentLanguages = contentLanguages,
                            offers = dictionaryPackOffers,
                            onChooseLookupLanguage = settingsVm::chooseLookupLanguage,
                            onAcceptOffer = settingsVm::acceptPackOffer,
                            onDeclineOffer = settingsVm::declinePackOffer,
                        ),
                        retranscription = EngineRetranscription(
                            engines = transcriptEngines,
                            status = retranscriptionStatus,
                            onStart = settingsVm::retranscribeMadeWith,
                            onCancel = settingsVm::cancelRetranscription,
                        ),
                        onBack = { showSettings = false },
                        directories = settingsVm.directories,
                        sync = SyncSettingsState(
                            enabled = settings.syncFile.isNotEmpty(),
                            status = syncStatus,
                            onUseFile = settingsVm::useSyncFile,
                            onSyncNow = settingsVm::syncNow,
                            onStop = settingsVm::stopSync,
                        ),
                        onDeviceModels = OnDeviceModelsState(
                            states = llmStates,
                            advice = settingsVm.llmAdvice,
                            onChoose = settingsVm::chooseLlm,
                            onDownload = settingsVm::downloadLlm,
                            onDelete = settingsVm::deleteLlm,
                            canExplainInJapanese = settingsVm.canExplainInJapanese,
                        ),
                    )
                }

                fullPlayer -> {
                    BackHandler {
                        when {
                            state.selection != null -> vm.clearSelection()
                            else -> vm.minimizePlayer()
                        }
                    }
                    val episode = state.episode
                    val chaptersUrl = episode?.chaptersUrl
                    val chapters by remember(chaptersUrl) {
                        chaptersUrl?.let { podcastsVm.chapters(it) } ?: flowOf(null)
                    }.collectAsStateWithLifecycle(null)
                    PlayerScreen(
                        state = state,
                        vm = vm,
                        pages = PlayerPages(
                            podcastTitle = podcasts.firstOrNull { it.podcast.id == episode?.podcastId }?.podcast?.title,
                            chapters = chapters,
                            queue = queue,
                            transcribingAhead = transcribingAhead,
                            upNext = UpNextActions(
                                vm::openEpisode,
                                podcastsVm::dequeue,
                                podcastsVm::moveInQueue,
                                { next -> podcastsVm.playNext(next, episode?.id) },
                                podcastsVm::playLast,
                            ),
                        ),
                        onShowDebug = onShowDebug,
                        onShowSettings = { showSettings = true },
                        askGemini = AskGeminiSetup(
                            GeminiStyle.fromSetting(settings.debugGeminiStyle),
                            settings.debugPauseForGemini,
                            QuestionStyle.fromSetting(settings.debugGeminiQuestion),
                        ).takeIf { debuggable },
                    )
                }

                else -> LibraryScreen(
                    tab = libraryTab,
                    onTabChange = { tab ->
                        if (tab == libraryTab && tab == LibraryTab.Podcasts) podcastsVm.closePodcast()
                        libraryTab = tab
                    },
                    podcastDetail = podcastDetail,
                    episodes = library,
                    queue = queue,
                    transcribingAhead = transcribingAhead,
                    podcasts = podcasts,
                    library = podcastLibrary,
                    onLibraryFilters = podcastsVm::setLibraryFilters,
                    onLibrarySort = podcastsVm::setPodcastSort,
                    refreshingPodcasts = refreshingPodcasts,
                    addPodcast = addPodcast,
                    import = import,
                    onOpenFile = vm::openFile,
                    onOpenEpisode = vm::openEpisode,
                    onDelete = vm::deleteEpisode,
                    onOpenPodcast = podcastsVm::openPodcast,
                    onSubscribe = podcastsVm::subscribe,
                    onStartAdd = podcastsVm::startAdd,
                    onSearchInput = podcastsVm::setSearchInput,
                    onSearch = podcastsVm::search,
                    onSearchFilters = podcastsVm::setSearchFilters,
                    onCancelAdd = podcastsVm::cancelAdd,
                    preview = PreviewActions(
                        onOpen = podcastsVm::openPreview,
                        onBack = podcastsVm::closePreview,
                        onSubscribe = podcastsVm::subscribe,
                        onOpenSubscribed = podcastsVm::openSubscribed,
                    ),
                    onRefreshPodcasts = podcastsVm::refreshAll,
                    onShowSettings = { showSettings = true },
                    onShowDebug = onShowDebug,
                    onDequeue = podcastsVm::dequeue,
                    onMoveInQueue = podcastsVm::moveInQueue,
                    onPlayNext = { episode -> podcastsVm.playNext(episode, state.episode?.id) },
                    onPlayLast = podcastsVm::playLast,
                    onImportOpml = podcastsVm::importOpml,
                    onFinishImport = podcastsVm::finishImport,
                    syncLostAccess = settings.syncFile.isNotEmpty() && syncStatus.lastError == SyncError.LostAccess,
                    onUseSyncFile = settingsVm::useSyncFile,
                )
            }
        }
        if (miniPick != null) {
            MiniPlayer(miniPick, onExpand = vm::expandMiniPlayer, onTogglePlay = vm::toggleMiniPlayer)
        }
    }
}
