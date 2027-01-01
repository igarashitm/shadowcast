package io.github.igarashitm.shadowcast.ui

import android.Manifest
import android.app.ActivityManager
import android.app.Application
import android.content.ComponentName
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import io.github.igarashitm.shadowcast.R
import io.github.igarashitm.shadowcast.ai.LlmChoice
import io.github.igarashitm.shadowcast.ai.LookupHold
import io.github.igarashitm.shadowcast.asr.AsrModel
import io.github.igarashitm.shadowcast.asr.AsrModels
import io.github.igarashitm.shadowcast.asr.EngineDecision
import io.github.igarashitm.shadowcast.asr.EngineTranscriber
import io.github.igarashitm.shadowcast.asr.ModelAdvisor
import io.github.igarashitm.shadowcast.asr.ParakeetRangeRecognizer
import io.github.igarashitm.shadowcast.asr.ParakeetTranscriber
import io.github.igarashitm.shadowcast.audio.AudioDecoder
import io.github.igarashitm.shadowcast.benchmark.GroundTruth
import io.github.igarashitm.shadowcast.benchmark.SpeakerReportRunner
import io.github.igarashitm.shadowcast.benchmark.TimingReport
import io.github.igarashitm.shadowcast.container
import io.github.igarashitm.shadowcast.data.Episode
import io.github.igarashitm.shadowcast.data.MiniPlayerPick
import io.github.igarashitm.shadowcast.data.PlayedRules
import io.github.igarashitm.shadowcast.data.RetranscribeQueue
import io.github.igarashitm.shadowcast.data.RetranscriptionStatus
import io.github.igarashitm.shadowcast.data.SessionFollowsPosition
import io.github.igarashitm.shadowcast.data.TranscribeAhead
import io.github.igarashitm.shadowcast.data.sourceFacts
import io.github.igarashitm.shadowcast.debug.DebugLog
import io.github.igarashitm.shadowcast.debug.Logger
import io.github.igarashitm.shadowcast.dictionary.DictionaryPackInfo
import io.github.igarashitm.shadowcast.feed.FeedText
import io.github.igarashitm.shadowcast.feed.FeedUrls
import io.github.igarashitm.shadowcast.language.JapaneseReading
import io.github.igarashitm.shadowcast.language.JapaneseWords
import io.github.igarashitm.shadowcast.language.LanguageFeatures
import io.github.igarashitm.shadowcast.language.Languages
import io.github.igarashitm.shadowcast.language.Words
import io.github.igarashitm.shadowcast.lookup.AnswerLanguage
import io.github.igarashitm.shadowcast.lookup.AnswerPath
import io.github.igarashitm.shadowcast.lookup.AnswerSection
import io.github.igarashitm.shadowcast.lookup.ClipFinder
import io.github.igarashitm.shadowcast.lookup.ClipSearch
import io.github.igarashitm.shadowcast.lookup.DictionaryOffer
import io.github.igarashitm.shadowcast.lookup.Explainer
import io.github.igarashitm.shadowcast.lookup.GeminiHandoffPlan
import io.github.igarashitm.shadowcast.lookup.GeminiNano
import io.github.igarashitm.shadowcast.lookup.IcuWordBreaker
import io.github.igarashitm.shadowcast.lookup.LanguageModel
import io.github.igarashitm.shadowcast.lookup.LookupCard
import io.github.igarashitm.shadowcast.lookup.LookupEngine
import io.github.igarashitm.shadowcast.lookup.LookupLanguage
import io.github.igarashitm.shadowcast.lookup.LookupRequest
import io.github.igarashitm.shadowcast.lookup.LookupStack
import io.github.igarashitm.shadowcast.lookup.LookupStatus
import io.github.igarashitm.shadowcast.lookup.LookupUpdates
import io.github.igarashitm.shadowcast.lookup.SelectionLookup
import io.github.igarashitm.shadowcast.lookup.SensePickSetting
import io.github.igarashitm.shadowcast.lookup.SentenceTranslation
import io.github.igarashitm.shadowcast.lookup.StandardVoice
import io.github.igarashitm.shadowcast.lookup.WordBreaker
import io.github.igarashitm.shadowcast.lookup.sectionsWithWords
import io.github.igarashitm.shadowcast.playback.PlaybackItems
import io.github.igarashitm.shadowcast.playback.PlaybackService
import io.github.igarashitm.shadowcast.speaker.ClusterSettings
import io.github.igarashitm.shadowcast.speaker.EpisodeSpeakers
import io.github.igarashitm.shadowcast.speaker.ModelState
import io.github.igarashitm.shadowcast.speaker.PodcastVoices
import io.github.igarashitm.shadowcast.speaker.SherpaSpeakerEmbedder
import io.github.igarashitm.shadowcast.speaker.SpeakerFinal
import io.github.igarashitm.shadowcast.speaker.SpeakerLabeling
import io.github.igarashitm.shadowcast.speaker.SpeakerPass
import io.github.igarashitm.shadowcast.speaker.SpeakerReport
import io.github.igarashitm.shadowcast.speaker.SpeakerTracker
import io.github.igarashitm.shadowcast.transcript.AdSpan
import io.github.igarashitm.shadowcast.transcript.Alignment
import io.github.igarashitm.shadowcast.transcript.AlignmentCodec
import io.github.igarashitm.shadowcast.transcript.AudioFileKey
import io.github.igarashitm.shadowcast.transcript.JapaneseTranscriptCorrector
import io.github.igarashitm.shadowcast.transcript.MlKitTranscriber
import io.github.igarashitm.shadowcast.transcript.NameFixers
import io.github.igarashitm.shadowcast.transcript.PhraseNavigation
import io.github.igarashitm.shadowcast.transcript.PlayingPhrases
import io.github.igarashitm.shadowcast.transcript.PublisherFallback
import io.github.igarashitm.shadowcast.transcript.PublisherTranscript
import io.github.igarashitm.shadowcast.transcript.ResumePoint
import io.github.igarashitm.shadowcast.transcript.SavedSync
import io.github.igarashitm.shadowcast.transcript.SourceFacts
import io.github.igarashitm.shadowcast.transcript.StoredAlignment
import io.github.igarashitm.shadowcast.transcript.TextUnits
import io.github.igarashitm.shadowcast.transcript.TimeMap
import io.github.igarashitm.shadowcast.transcript.TimedWord
import io.github.igarashitm.shadowcast.transcript.Transcriber
import io.github.igarashitm.shadowcast.transcript.TranscriberSampler
import io.github.igarashitm.shadowcast.transcript.TranscriptAligner
import io.github.igarashitm.shadowcast.transcript.TranscriptCorrector
import io.github.igarashitm.shadowcast.transcript.TranscriptSegment
import io.github.igarashitm.shadowcast.transcript.TranscriptSource
import io.github.igarashitm.shadowcast.transcript.TranscriptSources
import io.github.igarashitm.shadowcast.transcript.TranscriptWord
import io.github.igarashitm.shadowcast.transcript.TranscriptionError
import io.github.igarashitm.shadowcast.transcript.TranscriptionException
import io.github.igarashitm.shadowcast.transcript.TranscriptionStats
import io.github.igarashitm.shadowcast.transcript.TranscriptionUpdate
import io.github.igarashitm.shadowcast.transcript.TranslationPlan
import io.github.igarashitm.shadowcast.transcript.UntimedAlignment
import io.github.igarashitm.shadowcast.transcript.WordSelection
import io.github.igarashitm.shadowcast.transcript.WordTimes
import io.github.igarashitm.shadowcast.transcript.activeSegmentIndex
import io.github.igarashitm.shadowcast.transcript.renameSpeaker
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface TranscriptStatus {
    data object Idle : TranscriptStatus
    data object Preparing : TranscriptStatus

    /** Android's speech recognizer requires RECORD_AUDIO even for file input. */
    data object NeedsPermission : TranscriptStatus
    data object DownloadingModel : TranscriptStatus

    /** Downloading the transcript the publisher links from the feed. */
    data object LoadingPublisherTranscript : TranscriptStatus
    data class Transcribing(
        val processedMs: Long,
        val totalMs: Long,
        val engine: String = "",
        val stats: TranscriptionStats = TranscriptionStats(),
    ) : TranscriptStatus
    data object Done : TranscriptStatus
    data class Failed(val message: UiText) : TranscriptStatus
}

/** True while the player's own transcription is loading or running. */
val TranscriptStatus.isWorking: Boolean
    get() = this is TranscriptStatus.Preparing ||
        this is TranscriptStatus.LoadingPublisherTranscript ||
        this is TranscriptStatus.DownloadingModel ||
        this is TranscriptStatus.Transcribing

sealed interface TranslationStatus {
    data object Downloading : TranslationStatus
    data object Translating : TranslationStatus
    data object Done : TranslationStatus
    data class Failed(val message: UiText) : TranslationStatus
}

/** The transcript's translation into [language], shown under each phrase: [texts] by segment index. */
data class TranscriptTranslation(
    val language: LookupLanguage,
    val texts: Map<Int, String>,
    val status: TranslationStatus,
)

data class PlayerState(
    val episode: Episode? = null,
    val segments: List<TranscriptSegment> = emptyList(),
    val words: List<TranscriptWord> = emptyList(),
    val status: TranscriptStatus = TranscriptStatus.Idle,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val speed: Float = 1.0f,
    /** Segment being repeated, if phrase loop is on. */
    val loopSegment: Int? = null,
    /** Word indices selected for lookup. */
    val selection: IntRange? = null,
    val lookup: LookupStack? = null,
    val playbackError: UiText? = null,
    /** Full player on screen; otherwise the episode shows in the mini player. */
    val expanded: Boolean = true,
    /**
     * Counts the moves to a position another device reached ([SessionFollowsPosition]), each of
     * which places the transcript there again, as on open.
     */
    val placement: Int = 0,
    /** Duration reported by the player once the audio is loaded; 0 until then. */
    val durationMs: Long = 0L,
    /** The episode played to the end and nothing came after it, so the mini player offers the next pick. */
    val ended: Boolean = false,
    val translation: TranscriptTranslation? = null,
    /** Syncing a publisher transcript with this download's audio (#56); null for other transcripts. */
    val sync: SyncState? = null,
    /** Inserted ads by the index of the segment after them, shown above it. */
    val adsBefore: Map<Int, AdSpan> = emptyMap(),
    /** Which transcript is shown, and which the episode can show ([TranscriptSources]). */
    val source: TranscriptSource = TranscriptSource.DEVICE,
    val sources: List<TranscriptSource> = listOf(TranscriptSource.DEVICE),
    /** About the publisher transcript while the on-device one is shown: timing it, or why it couldn't be loaded. */
    val publisherNote: UiText? = null,
    /** The first-use prompt to download a Parakeet model (#40), while it's open. */
    val modelOffer: ModelOffer? = null,
    /** About the transcription engine: too slow, or switched after crashes; null when there's nothing to say. */
    val engineNote: EngineNote? = null,
    /** The dictionary pack the first lookup offers to download (#50, #65), until accepted or dismissed. */
    val dictionaryOffer: DictionaryPackInfo? = null,
    /** Bilingual packs to ask about after the user chose a lookup language (#82), first one shown. */
    val packOffers: List<DictionaryPackInfo> = emptyList(),
    /** The on-device lookup model the card offers to download (#43), until accepted or declined. */
    val llmOffer: LlmChoice.Offer? = null,
    /** About hearing the word (#65): e.g. no voice installed for its language. */
    val lookupNote: LookupNote? = null,
    /** "As said here" is looking for the words in the audio ([ClipFinder]). */
    val findingHere: Boolean = false,
    /** Speaker names the app put on itself (publisher transcript, remembered voice), which the user can reject. */
    val autoSpeakers: Set<String> = emptySet(),
    /** The open episode's language (#59), e.g. "en" or "ja": what it is transcribed, looked up and translated from. */
    val language: String = Languages.ENGLISH,
    /** Whether the open episode is an opened file, whose language is chosen in the player (podcasts set it on their page). */
    val isFile: Boolean = false,
) {
    /** The transcript is shown as text only ([SyncState.TextOnly]): its times say nothing about the audio. */
    val textOnly: Boolean
        get() = sync == SyncState.TextOnly

    /** Nothing on the device recognizes speech ([PublisherFallback]), so transcribing on the device isn't offered. */
    val noRecognizer: Boolean
        get() = sync == SyncState.PublisherTimings || sync == SyncState.TextOnly

    /** The segments whose times are the audio's, for seeking, loops and phrases: none while [textOnly]. */
    val timedSegments: List<TranscriptSegment>
        get() = if (textOnly) emptyList() else segments

    /** What made the transcript shown, e.g. "Publisher (WebVTT)" or "ML Kit Basic". */
    val transcriptLabel: String?
        get() = if (source == TranscriptSource.PUBLISHER) episode?.publisherEngine else episode?.transcriptEngine
}

/**
 * The models the first-use prompt offers. [caution] is what speaks against the larger one on this
 * device; [withGeminiNano] when Gemini Nano transcribes until then, rather than ML Kit Basic.
 */
data class ModelOffer(
    val caution: ModelAdvisor.Caution? = null,
    val withGeminiNano: Boolean = false,
    val models: List<AsrModel> = AsrModels.PARAKEET,
)

/** A note on the lookup card about hearing the word (#65). */
sealed interface LookupNote {
    /** No text-to-speech engine is installed at all. */
    data object NoTtsEngine : LookupNote

    /** No text-to-speech voice for [language] (a code); the card links to Android's voice installer. */
    data class InstallVoice(val language: String) : LookupNote
}

/** A note about the transcription engine, shown above the transcript until dismissed. */
data class EngineNote(val text: UiText, val offersSmallerModel: Boolean)

/** How a publisher transcript lines up with the downloaded audio, which may have inserted ads (#56). */
sealed interface SyncState {
    data object Syncing : SyncState

    /** Android's speech recognizer, used for the samples, needs RECORD_AUDIO even for files. */
    data object NeedsPermission : SyncState
    data class Synced(val ads: Int) : SyncState
    data class Failed(val message: UiText) : SyncState

    /** Nothing on the device recognizes speech, so the publisher's timings are used as they are ([PublisherFallback]). */
    data object PublisherTimings : SyncState

    /**
     * An untimed publisher transcript that nothing on the device can time ([PublisherFallback]):
     * shown as text, without highlighting, jumping to words or phrase navigation.
     */
    data object TextOnly : SyncState
}

/**
 * Owns the player screen's state and background work (transcription, lookup), so it survives
 * rotation. Playback itself runs in [PlaybackService]; this connects to it with a [MediaController]
 * and picks up an episode that is still playing when the screen comes back.
 */
class ShadowcastViewModel(app: Application) : AndroidViewModel(app) {
    private val store = app.container.episodes
    private val publisherTranscripts = app.container.publisherTranscripts
    private val nowPlaying = app.container.nowPlaying

    // Transcription and lookups share Gemini Nano, which runs one request at a time.
    private val modelGate = app.container.modelGate
    private val settings = app.container.settings
    private val parakeet = app.container.parakeet
    private val mlKitAdvanced = MlKitTranscriber(app, modelGate, useGeminiNano = { true })
    private val transcriber = EngineTranscriber(
        engine = { settings.current.engine },
        installed = parakeet::installed,
        advancedAvailable = mlKitAdvanced::advancedAvailable,
        advanced = mlKitAdvanced,
        basic = MlKitTranscriber(app, modelGate, useGeminiNano = { false }),
        parakeet = { model ->
            ParakeetTranscriber(
                app,
                parakeet.engine,
                model,
                slowFactor = { if (settings.current.debugSlowParakeet) DEBUG_SLOW_FACTOR else 1.0 },
                onMeasured = parakeet::recordSpeed,
            )
        },
        onOffer = ::offerParakeetModel,
        pause = app.container.transcriptionPause,
    )
    private val gemini = GeminiNano()

    private val lookups = LookupEngine(
        Explainer(
            gemini,
            modelGate,
            enabled = { settings.current.useGeminiNano },
            local = { language ->
                app.container.onDeviceLookup.forLookup(
                    language.code,
                    settings.current.onDeviceLlm,
                    chosenLlm(),
                    AnswerPath.fromSetting(settings.current.debugAnswerPath),
                )
            },
        ),
        app.container.translator,
        answerLanguage = AnswerLanguage(app.container.languageIdentifier),
        dictionary = app.container.dictionaries,
        sentences = SentenceTranslation(modelGate) {
            val model = if (settings.current.onDeviceLlm) app.container.onDeviceLookup.translator() else null
            model?.takeUnless { SentenceTranslation.hasGemini(gemini) }
        },
    )

    private val translator = app.container.translator
    private val speakerModels = app.container.speakerModels

    /** The open episode's speaker names (#41), loaded with it, for phrases still to come. */
    private var speakerNames = EpisodeSpeakers()

    /** The open episode's podcast voices, for naming recurring hosts while transcribing. */
    private var podcastVoices = PodcastVoices()

    /** The open episode's running speaker labelling, whose centroids name recurring hosts live. */
    private var liveLabeling: SpeakerLabeling? = null
    private val speakerPass = SpeakerPass(app, app.container.episodes, app.container.modelGate)
    private var translationJob: Job? = null

    private val controllerFuture: ListenableFuture<MediaController> =
        MediaController.Builder(app, SessionToken(app, ComponentName(app, PlaybackService::class.java))).buildAsync()
    private val connected = CompletableDeferred<MediaController>()

    /** Null until connected to the playback service (a few milliseconds after start). */
    private var player: MediaController? = null

    private val _library = MutableStateFlow<List<Episode>>(emptyList())
    val library: StateFlow<List<Episode>> = _library.asStateFlow()

    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    /** The loaded episode as stored now, with what sync applied since it was opened. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val loadedStored: Flow<Episode?> =
        _state.map { it.episode?.id }.distinctUntilChanged().flatMapLatest { id ->
            id?.let(store::observe)
                ?: flowOf(null)
        }

    /** What the mini player shows ([MiniPlayerPick]); null hides it. */
    val miniPlayer: StateFlow<MiniPlayerPick?> =
        combine(
            _state,
            loadedStored,
            store.observeLastOpened(),
            store.observeQueue(),
            nowPlaying.playingChangedAt,
        ) { s, stored, last, queue, activeAt ->
            val loaded = s.episode?.let { episode -> stored?.takeIf { it.id == episode.id } ?: episode }
            MiniPlayerPick.of(loaded, s.ended, s.positionMs, s.isPlaying, last, queue, activeAt) { it.uri != null }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private var transcription: Job? = null

    /** The open episode's publisher transcript should be loaded (decided by [showTranscript]). */
    private var pendingPublisherLoad = false
    private var lookupJob: Job? = null
    private val lookupUpdates = LookupUpdates(WORD_BREAKER)

    /** The open episode's publisher transcript sync, when it was applied; the saved file stays in transcript time. */
    private var timeMap: TimeMap? = null
    private var wordSelection: WordSelection? = null

    private val foreground = MutableStateFlow(false)

    /** An episode being opened, so transcribing ahead leaves it alone. */
    private val claimed = MutableStateFlow<String?>(null)
    private val aheadFailed = MutableStateFlow<Set<String>>(emptySet())
    private val _transcribingAhead = MutableStateFlow<String?>(null)

    /** The episode being transcribed in the background (Up Next ahead, or re-transcription), if any. */
    val transcribingAhead: StateFlow<String?> = _transcribingAhead.asStateFlow()

    private val retranscribeQueue = app.container.retranscribe

    /** What re-transcription is doing, or null when nothing is queued. */
    val retranscription: StateFlow<RetranscriptionStatus?> =
        combine(retranscribeQueue.queue, _transcribingAhead, store.observeTranscribed()) { queue, running, episodes ->
            RetranscriptionStatus.of(queue, running?.let { id -> episodes.firstOrNull { it.id == id } })
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        DebugLog.init(app)
        controllerFuture.addListener({
            val controller = runCatching { controllerFuture.get() }.getOrElse { e ->
                DebugLog.e("Player", "Couldn't connect to the playback service", e)
                return@addListener
            }
            player = controller
            controller.addListener(listener)
            connected.complete(controller)
            viewModelScope.launch { followPlayer(controller, expand = true) }
        }, ContextCompat.getMainExecutor(app))
        viewModelScope.launch { refreshLibrary() }
        viewModelScope.launch {
            parakeet.notice.collect { notice ->
                if (notice !=
                    null
                ) {
                    val text = UiText.of(
                        R.string.player_fell_back,
                        PlayerText.modelTitle(notice.from),
                        PlayerText.modelTitle(notice.to),
                    )
                    _state.update { it.copy(engineNote = EngineNote(text, offersSmallerModel = false)) }
                }
            }
        }
        viewModelScope.launch { trackPlayback() }
        viewModelScope.launch { holdLookupModel() }
        viewModelScope.launch { unloadWhenGone() }
        viewModelScope.launch { transcribeAhead() }
        viewModelScope.launch { pauseForBenchmarks() }
        viewModelScope.launch { retranscribeCurrentFirst() }
        viewModelScope.launch {
            _state.map {
                Triple(it.episode?.id, it.timedSegments, it.adsBefore.values.toList())
            }.distinctUntilChanged().collect { (id, segments, ads) ->
                nowPlaying.view.value = id?.let { PlayingPhrases(it, segments, ads) }
            }
        }
        viewModelScope.launch {
            _state.map { it.loopSegment != null }.distinctUntilChanged().collect { nowPlaying.looping.value = it }
        }
        viewModelScope.launch {
            combine(
                foreground,
                _state.map {
                    it.expanded && it.episode != null
                },
            ) { shown, expanded -> shown && expanded }
                .distinctUntilChanged()
                .collect { onScreen ->
                    nowPlaying.playerOnScreen.value = onScreen
                    if (onScreen) app.container.deviceSync.request("player opened")
                }
        }
        viewModelScope.launch {
            nowPlaying.syncedPosition.collect { synced ->
                _state.update {
                    val target = SessionFollowsPosition.of(synced, it.episode?.id, it.isPlaying, it.positionMs)
                    if (target == null) it else it.copy(positionMs = target, placement = it.placement + 1)
                }
            }
        }
        viewModelScope.launch { app.container.deviceSync.pollWhile(foreground) }
    }

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.update {
                it.copy(
                    isPlaying = isPlaying,
                    positionMs = player?.currentPosition ?: it.positionMs,
                )
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val ended = playbackState == Player.STATE_ENDED
            val duration = player?.duration?.takeIf { it > 0 }
            _state.update {
                if (it.ended == ended && (duration == null || it.durationMs == duration)) {
                    it
                } else {
                    it.copy(ended = ended, durationMs = duration ?: it.durationMs)
                }
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val controller = player ?: return
            viewModelScope.launch { followPlayer(controller, expand = false) }
        }

        override fun onPlayerError(error: PlaybackException) {
            DebugLog.e("Player", "Playback error ${error.errorCodeName}", error)
            _state.update {
                it.copy(
                    playbackError = UiText.of(R.string.player_playback_error, error.errorCodeName),
                )
            }
        }
    }

    /**
     * Shows the episode the service is playing when it isn't the one on screen: after the screen was
     * gone while playing in the background ([expand] reopens the full player), or when Up Next moved
     * on to the next episode.
     */
    private suspend fun followPlayer(controller: MediaController, expand: Boolean) {
        val id = controller.currentMediaItem?.mediaId?.ifEmpty { null } ?: return
        if (_state.value.episode?.id == id) return
        val episode = store.get(id) ?: return
        DebugLog.i("Player", "Following \"${episode.title}\" from the playback service")
        val expanded = expand || _state.value.expanded
        open(episode.copy(positionMs = controller.currentPosition), autoPlay = false, expand = expanded)
        _state.update { it.copy(isPlaying = controller.isPlaying, speed = controller.playbackParameters.speed) }
    }

    // ---- Library ----

    /** Opens a newly picked file (or one already in the library) and starts playing. */
    fun openFile(uri: Uri) {
        viewModelScope.launch { open(store.openOrCreate(uri), autoPlay = true) }
    }

    /** Opens an episode whose audio is on the device; podcast episodes need downloading first. */
    fun openEpisode(episode: Episode) {
        if (episode.uri == null) return
        viewModelScope.launch { store.markOpened(episode.id)?.let { open(it, autoPlay = false) } }
    }

    fun deleteEpisode(episode: Episode) {
        viewModelScope.launch {
            if (_state.value.episode?.id == episode.id) unload()
            store.delete(episode.id)
            refreshLibrary()
        }
    }

    /**
     * The mini player's play button: plays or pauses the loaded episode, or loads the offered pick
     * ([MiniPlayerPick]) and starts it right away, without opening the full player.
     */
    fun toggleMiniPlayer() {
        val pick = miniPlayer.value ?: return
        if (pick.loaded) togglePlay() else openPick(pick, play = true)
    }

    /** Tapping the mini player: the full player, loading the offered pick first (paused) if that's what it shows. */
    fun expandMiniPlayer() {
        val pick = miniPlayer.value ?: return
        if (pick.loaded) expandPlayer() else openPick(pick, play = false)
    }

    private fun openPick(pick: MiniPlayerPick, play: Boolean) {
        if (pick.episode.uri == null) return
        viewModelScope.launch {
            val opened = store.markOpened(pick.episode.id) ?: return@launch
            open(opened, autoPlay = play, expand = !play)
        }
    }

    fun expandPlayer() = _state.update { if (it.episode != null) it.copy(expanded = true) else it }

    /** Leaves the full player; the episode keeps playing in the mini player. */
    fun minimizePlayer() {
        cancelFindingHere()
        clearSelection()
        _state.update { it.copy(expanded = false) }
        viewModelScope.launch { refreshLibrary() }
    }

    /**
     * Stops playback and forgets the loaded episode, when it was removed from Recent or its audio is
     * gone; the mini player moves on to the next pick. The service saves the position when the
     * player pauses.
     */
    private fun unload() {
        player?.run {
            pause()
            stop()
            clearMediaItems()
        }
        transcription?.cancel()
        lookupJob?.cancel()
        cancelFindingHere()
        clipFinder.forget()
        _state.value = PlayerState(speed = _state.value.speed)
        viewModelScope.launch { refreshLibrary() }
    }

    /** Unloads the episode in the player once it's no longer in the database or its download was deleted. */
    private suspend fun unloadWhenGone() {
        _state.map { it.episode?.id }.distinctUntilChanged().collectLatest { id ->
            id ?: return@collectLatest
            store.observe(id).first { it == null || it.uri == null }
            DebugLog.i("Player", "Episode $id is gone or lost its audio; unloading it")
            unload()
        }
    }

    private suspend fun refreshLibrary() {
        _library.value = store.list()
    }

    private suspend fun open(episode: Episode, autoPlay: Boolean, expand: Boolean = true) {
        if (episode.uri == null) return
        claimed.value = episode.id
        try {
            _transcribingAhead.first { it != episode.id }
            load(episode, autoPlay, expand)
        } finally {
            claimed.value = null
        }
        startTranslation()
        resumeTranscriptionIfNeeded()
        syncIfNeeded()
    }

    // ---- Publisher transcript sync (#56) ----

    /** What the player shows for a saved transcript, synced with the audio when that's known. */
    private class SyncedView(val segments: List<TranscriptSegment>, val sync: SyncState?, val map: TimeMap?)

    /**
     * A publisher transcript in audio time when this download was synced (the saved map's key
     * matches the file), otherwise as published and marked for syncing. Other transcripts are
     * already in audio time.
     */
    private suspend fun syncedView(episode: Episode, raw: List<TranscriptSegment>): SyncedView {
        val uri = episode.uri
        val view = SavedSync.view(
            episode.publisherEngine,
            episode.alignment,
            raw,
            episode.durationMs,
            hasAudio = uri != null,
            fileKey = { uri?.let { AudioFileKey.of(getApplication(), it) } },
        )
        return when (view) {
            is SavedSync.View.AsIs -> SyncedView(view.segments, null, view.map)

            is SavedSync.View.Synced -> SyncedView(view.segments, SyncState.Synced(view.map.ads.size), view.map)

            is SavedSync.View.Failed ->
                SyncedView(view.segments, syncState(recognizerAvailable = true, failed = true), null)

            is SavedSync.View.NeedsSync -> {
                if (view.discarded != null) {
                    DebugLog.w(
                        "Sync",
                        "Discarding the saved sync of \"${episode.title}\": it has ${view.discarded}; syncing again",
                    )
                    store.update(episode.id) { it.copy(alignment = null) }
                }
                SyncedView(view.segments, SyncState.Syncing, null)
            }
        }
    }

    /** Starts syncing the open episode's publisher transcript, when it's waiting for that. */
    private fun syncIfNeeded() {
        val s = _state.value
        val episode = s.episode ?: return
        if (s.sync != SyncState.Syncing || transcription?.isActive == true) return
        transcription = viewModelScope.launch {
            if (micPermissionMissing()) {
                _state.update { it.copy(sync = SyncState.NeedsPermission) }
                return@launch
            }
            store.get(episode.id)?.let { syncTranscript(it) }
        }
    }

    /**
     * Recognizes samples of [episode]'s audio, matches them to its publisher transcript and saves
     * the time map for this file ([TranscriptAligner]); the open episode then shows in audio time.
     */
    private suspend fun syncTranscript(episode: Episode) {
        val app = getApplication<Application>()
        val uri = episode.uri ?: return
        val key = AudioFileKey.of(app, uri) ?: return
        val raw = store.loadTranscript(episode.id, TranscriptSource.PUBLISHER)
        val words = raw.flatMap { it.words }.map { TimedWord(it.text, it.startMs) }
        val durationMs = episode.durationMs.takeIf { it > 0 } ?: AudioDecoder.durationMs(app, uri)
        DebugLog.i("Sync", "Syncing the publisher transcript of \"${episode.title}\" with its audio")
        val language = languageOf(episode)
        val playing = player?.currentPosition?.takeIf { _state.value.episode?.id == episode.id && it > 0 }
        val result = try {
            TranscriptAligner(
                words,
                durationMs,
                TranscriberSampler(transcriber, uri, language),
                Logger.debugLog("Sync"),
                TextUnits.forLanguage(language),
                firstAtMs = playing,
            ).align()
        } catch (e: TranscriptionException) {
            if (!PublisherFallback.meansNoRecognizer(e.error)) throw e
            DebugLog.i(
                "Sync",
                "Can't sync \"${episode.title}\": ${e.message}; using the publisher's timings as they are",
            )
            if (_state.value.episode?.id == episode.id && _state.value.source == TranscriptSource.PUBLISHER) {
                _state.update { it.copy(sync = syncState(recognizerAvailable = false, failed = false)) }
            }
            return
        }
        val stored = when (result) {
            is Alignment.Aligned -> StoredAlignment(key, result.map)
            is Alignment.Failed -> StoredAlignment(key, null, result.reason)
        }
        store.update(episode.id) { it.copy(alignment = AlignmentCodec.encode(stored)) }
        if (_state.value.episode?.id != episode.id || _state.value.source != TranscriptSource.PUBLISHER) return
        val map = stored.map
        timeMap = map
        val segments = map?.apply(raw) ?: raw
        _state.update {
            it.copy(
                episode = it.episode?.copy(alignment = AlignmentCodec.encode(stored)),
                segments = segments,
                words = segments.flatMap { s -> s.words },
                sync = map?.let { m -> SyncState.Synced(m.ads.size) }
                    ?: syncState(recognizerAvailable = true, failed = true),
                adsBefore = map?.adsBefore(segments).orEmpty(),
            )
        }
    }

    /** The note on a timed publisher transcript that wasn't synced ([PublisherFallback]); null once it is. */
    private fun syncState(recognizerAvailable: Boolean, failed: Boolean): SyncState? =
        when (PublisherFallback.decide(timed = true, recognizerAvailable = recognizerAvailable, failed = failed)) {
            PublisherFallback.Outcome.PUBLISHER_TIMINGS -> SyncState.PublisherTimings
            PublisherFallback.Outcome.FAILED -> SyncState.Failed(UiText.of(R.string.player_sync_failed))
            PublisherFallback.Outcome.LINED_UP, PublisherFallback.Outcome.TEXT_ONLY -> null
        }

    /**
     * Shows [episode]'s untimed publisher transcript as text, when on-device transcription, which
     * would time it (#57), can't run here ([PublisherFallback.Outcome.TEXT_ONLY]). The text is
     * fetched first if it isn't saved yet. False when there's no text to show.
     */
    private suspend fun showTextOnly(episode: Episode): Boolean {
        val url = episode.textTranscriptUrl ?: return false
        val type = episode.textTranscriptType ?: return false
        val paragraphs = store.loadTextTranscript(episode.id) ?: try {
            publisherTranscripts.loadText(url, type).also { store.saveTextTranscript(episode.id, it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DebugLog.w("Transcription", "Untimed publisher transcript of \"${episode.title}\" couldn't be loaded", e)
            return false
        }
        val language = languageOf(episode)
        val segments = withContext(Dispatchers.Default) { PublisherFallback.textOnly(paragraphs, language) }
        if (segments.isEmpty() || _state.value.episode?.id != episode.id) return false
        DebugLog.i(
            "Transcription",
            "Showing the untimed publisher transcript of \"${episode.title}\" as text: " +
                "${segments.size} phrases, no on-device recognition to time it",
        )
        _state.update {
            it.copy(
                segments = segments,
                words = segments.flatMap { s -> s.words },
                status = TranscriptStatus.Done,
                source = TranscriptSource.PUBLISHER,
                sync = SyncState.TextOnly,
                adsBefore = emptyMap(),
                loopSegment = null,
                publisherNote = null,
            )
        }
        startTranslation()
        return true
    }

    // ---- Transcript translation ----

    /** Shows (or with null, hides) a translation under each phrase, for this and later episodes. */
    fun setTranscriptTranslation(language: LookupLanguage?) {
        settings.update { it.copy(transcriptTranslation = language?.code.orEmpty()) }
        startTranslation()
    }

    private fun startTranslation() {
        translationJob?.cancel()
        val episode = _state.value.episode
        val language = settings.current.transcriptTranslation.ifEmpty { null }?.let(LookupLanguage::of)
        if (episode == null || language == null || language.code == _state.value.language) {
            _state.update { it.copy(translation = null) }
            return
        }
        val source = _state.value.source
        translationJob = viewModelScope.launch { translate(episode.id, language, source) }
    }

    /**
     * Translates the transcript phrase by phrase, starting at the one being played (see
     * [TranslationPlan]), saving each so reopening doesn't translate again. New phrases from a
     * transcription in progress are picked up as they arrive.
     */
    private suspend fun translate(id: String, language: LookupLanguage, source: TranscriptSource) {
        val sourceLanguage = _state.value.language
        val saved = store.loadTranslations(id, language.code, source)
        setTranslation(language) { TranscriptTranslation(language, saved, TranslationStatus.Translating) }
        try {
            if (!translator.isReady(sourceLanguage, language.code)) {
                setTranslation(language) { it?.copy(status = TranslationStatus.Downloading) }
                translator.download(sourceLanguage, language.code)
            }
            while (true) {
                val s = _state.value
                val texts = s.translation?.texts ?: return
                if (s.episode?.id != id) return
                val from = activeSegmentIndex(s.segments, s.positionMs).coerceAtLeast(0)
                val next = TranslationPlan.next(s.segments, texts.keys, from)
                val segment = next?.let { index -> s.segments.firstOrNull { it.index == index } }
                if (segment == null) {
                    val status = if (s.status ==
                        TranscriptStatus.Done
                    ) {
                        TranslationStatus.Done
                    } else {
                        TranslationStatus.Translating
                    }
                    setTranslation(language) { it?.copy(status = status) }
                    _state.first {
                        it.segments.size != s.segments.size || it.status != s.status || it.episode?.id != id
                    }
                    continue
                }
                val input = withContext(Dispatchers.Default) { TranslationPlan.input(segment, sourceLanguage) }
                val text = translator.translate(input, sourceLanguage, language.code)
                store.appendTranslation(id, language.code, segment.index, text, source)
                setTranslation(language) {
                    it?.copy(texts = it.texts + (segment.index to text), status = TranslationStatus.Translating)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DebugLog.w("Translation", "Translating the transcript into ${language.code} failed", e)
            setTranslation(language) {
                it?.copy(
                    status = TranslationStatus.Failed(
                        UiText.of(
                            R.string.player_translation_failed,
                            PlayerText.languageName(language),
                            e.message ?: e.javaClass.simpleName,
                        ),
                    ),
                )
            }
        }
    }

    private fun setTranslation(language: LookupLanguage, change: (TranscriptTranslation?) -> TranscriptTranslation?) {
        _state.update { s ->
            val current = s.translation?.takeIf { it.language == language }
            s.copy(translation = change(current))
        }
    }

    private suspend fun load(episode: Episode, autoPlay: Boolean, expand: Boolean) {
        DebugLog.i(
            "Library",
            "Open \"${episode.title}\" (${episode.id}) at ${episode.positionMs} ms; " +
                "transcribed ${episode.transcribedMs} ms, complete=${episode.transcriptComplete}",
        )
        transcription?.cancel()
        lookupJob?.cancel()
        cancelFindingHere()
        clipFinder.forget()
        wordSelection = null
        speakerNames = store.loadSpeakerNames(episode.id)
        podcastVoices = speakerPass.podcastVoices(episode)

        val startMs = PlayedRules.openPosition(
            episode.positionMs,
            playerMs = player?.takeIf { it.currentMediaItem?.mediaId == episode.id }?.currentPosition,
            episode.durationMs,
            played = episode.playedAt != null,
        )
        val language = languageOf(episode)
        if (language != Languages.ENGLISH) DebugLog.i("Library", "\"${episode.title}\" is in $language")
        if (Words.unspaced(language)) viewModelScope.launch(Dispatchers.Default) { JapaneseWords.warmUp() }
        _state.update {
            PlayerState(
                episode = episode,
                positionMs = startMs,
                speed = it.speed,
                expanded = expand,
                language = language,
                isFile = episode.podcastId == null,
            )
        }
        showTranscript(episode)

        val player = connected.await()
        if (player.currentMediaItem?.mediaId != episode.id) {
            val item = PlaybackItems.of(episode) ?: return
            player.setMediaItem(item, startMs)
            player.setPlaybackSpeed(_state.value.speed)
            player.prepare()
        }
        if (autoPlay) player.play()
    }

    /**
     * Continues transcription from the last saved phrase, unless it's done or permission is missing.
     * An episode with nothing transcribed yet uses the publisher's transcript when the feed links
     * one, and falls back to on-device transcription if that can't be used.
     */
    private suspend fun resumeTranscriptionIfNeeded() {
        val s = _state.value
        val episode = s.episode ?: return
        if (transcription?.isActive == true) return
        if (s.source == TranscriptSource.PUBLISHER) {
            if (s.segments.isEmpty() && pendingPublisherLoad) {
                transcription = viewModelScope.launch { loadPublisher(episode) }
            }
            return
        }
        val untimed = episode.transcriptUrl == null && episode.textTranscriptUrl != null
        if (untimed && pendingPublisherLoad && s.status == TranscriptStatus.Done) {
            pendingPublisherLoad = false
            viewModelScope.launch { timeUntimed(episode.id) }
        }
        if (s.status == TranscriptStatus.Done) return
        transcribeOnDevice()
    }

    /**
     * Times [id]'s untimed publisher transcript (HTML or plain text) by its complete on-device
     * transcript ([UntimedAlignment]) and saves it as the publisher's, with the inserted ads it
     * found. A failure, to fetch the text or to align it, is remembered with a time to try again.
     */
    private suspend fun timeUntimed(id: String) {
        val episode = store.get(id) ?: return
        val url = episode.textTranscriptUrl ?: return
        val type = episode.textTranscriptType ?: return
        if (episode.publisherEngine != null || !episode.transcriptComplete) return
        suspend fun failed(reason: String) {
            DebugLog.w("Transcription", "Untimed publisher transcript of \"${episode.title}\": $reason")
            store.update(id) {
                it.copy(
                    publisherError = reason,
                    publisherRetryAt =
                        System.currentTimeMillis() + TranscriptSources.RETRY_AFTER_MS,
                )
            }
        }
        val paragraphs = store.loadTextTranscript(id) ?: try {
            publisherTranscripts.loadText(url, type).also { store.saveTextTranscript(id, it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed(e.message ?: e.javaClass.simpleName)
            null
        }
        if (paragraphs != null) {
            val recognized = store.loadTranscript(id)
            val language = languageOf(episode)
            val result = withContext(Dispatchers.Default) { UntimedAlignment.align(paragraphs, recognized, language) }
            when (result) {
                is UntimedAlignment.Result.Timed -> {
                    store.replaceTranscript(id, result.segments, TranscriptSource.PUBLISHER)
                    val key = episode.uri?.let { AudioFileKey.of(getApplication(), it) }.orEmpty()
                    val ads = StoredAlignment(key, TimeMap(listOf(TimeMap.Piece(0, 0)), result.ads))
                    store.update(id) {
                        it.copy(
                            publisherEngine = PublisherTranscript.TIMED_ON_DEVICE,
                            publisherError = null,
                            publisherRetryAt = null,
                            alignment = AlignmentCodec.encode(ads),
                        )
                    }
                    DebugLog.i(
                        "Transcription",
                        "Timed the publisher transcript of \"${episode.title}\": ${result.segments.size} phrases, " +
                            "${(result.matchedShare * 100).toInt()}% of its words matched, ${result.ads.size} inserted ads",
                    )
                }

                is UntimedAlignment.Result.Failed -> failed("couldn't time it with the audio: ${result.reason}")
            }
        }
        if (_state.value.episode?.id == id && _state.value.source == TranscriptSource.DEVICE) {
            store.get(id)?.let { showTranscript(it) }
            startTranslation()
        }
    }

    // ---- Transcript sources (#57) ----

    private fun sourceFacts(episode: Episode) = episode.sourceFacts()

    /**
     * Shows [episode]'s transcript from the source [TranscriptSources] picks (the publisher's in
     * audio time when synced, #56), and notes whether the publisher's still has to be loaded.
     */
    private suspend fun showTranscript(episode: Episode) {
        val facts = sourceFacts(episode)
        val decision = TranscriptSources.decide(facts, System.currentTimeMillis())
        pendingPublisherLoad = decision.loadPublisher
        val view = if (decision.show == TranscriptSource.PUBLISHER) {
            syncedView(episode, store.loadTranscript(episode.id, TranscriptSource.PUBLISHER))
        } else {
            SyncedView(correctedByPublisherText(episode, store.loadTranscript(episode.id)), null, null)
        }
        timeMap = view.map
        val segments = view.segments
        val done = segments.isNotEmpty() && (decision.show == TranscriptSource.PUBLISHER || episode.transcriptComplete)
        val note = when {
            decision.timingPublisher -> UiText.of(R.string.player_timing_publisher)

            decision.show == TranscriptSource.DEVICE && facts.choice != TranscriptSource.DEVICE &&
                facts.publisherLinked && episode.publisherError != null ->
                UiText.of(R.string.player_publisher_failed, episode.publisherError.orEmpty())

            else -> null
        }
        _state.update {
            it.copy(
                episode = episode,
                segments = segments,
                words = segments.flatMap { s -> s.words },
                sync = view.sync,
                adsBefore = view.map?.adsBefore(segments).orEmpty(),
                status = if (done) TranscriptStatus.Done else TranscriptStatus.Preparing,
                source = decision.show,
                sources = TranscriptSources.available(facts),
                publisherNote = note,
            )
        }
    }

    /**
     * The on-device transcript with words corrected against the episode's untimed publisher text
     * ([TranscriptCorrector]), when it has one fetched already: for the on-device view and for a
     * publisher text that couldn't be timed. Only what's shown changes; the saved transcript stays
     * as recognized, and each correction goes to the debug log, like the name corrections.
     */
    private suspend fun correctedByPublisherText(
        episode: Episode,
        segments: List<TranscriptSegment>,
    ): List<TranscriptSegment> {
        if (episode.textTranscriptUrl == null || segments.isEmpty()) return segments
        val language = languageOf(episode)
        if (!LanguageFeatures.nameCorrection(language)) return segments
        val paragraphs = store.loadTextTranscript(episode.id) ?: return segments
        val (corrected, changes) = withContext(Dispatchers.Default) {
            if (language == Languages.JAPANESE) {
                JapaneseTranscriptCorrector.correct(segments, paragraphs)
            } else {
                TranscriptCorrector.correct(segments, paragraphs)
            }
        }
        if (changes.isNotEmpty()) {
            DebugLog.i("Transcription", "Corrected ${changes.size} words against the publisher's text")
            for (change in changes.take(MAX_LOGGED_CORRECTIONS)) {
                DebugLog.i("Transcription", "  transcript: \"${change.from}\" → \"${change.to}\"")
            }
        }
        return corrected
    }

    /**
     * Shows the [source] transcript of the open episode from now on, remembered for it; switching
     * is instant, since every source keeps its own transcript and translations. Choosing the
     * publisher's tries loading it again right away.
     */
    fun setTranscriptSource(source: TranscriptSource) {
        val episode = _state.value.episode ?: return
        DebugLog.i("Transcription", "Transcript source of \"${episode.title}\": ${source.key}")
        viewModelScope.launch {
            transcription?.cancelAndJoin()
            translationJob?.cancelAndJoin()
            store.update(episode.id) {
                it.copy(
                    transcriptSource = source.key,
                    publisherRetryAt = if (source == TranscriptSource.PUBLISHER) null else it.publisherRetryAt,
                )
            }
            val updated = store.get(episode.id) ?: return@launch
            wordSelection = null
            _state.update { it.copy(loopSegment = null, selection = null, translation = null) }
            showTranscript(updated)
            startTranslation()
            resumeTranscriptionIfNeeded()
            syncIfNeeded()
        }
    }

    /**
     * Loads the publisher's timed transcript into its own slot and shows it, then syncs it with
     * the download (#56). A failure (often just offline) is remembered with a time to try again,
     * and the on-device transcript is shown meanwhile, with the reason.
     */
    private suspend fun loadPublisher(episode: Episode) {
        val url = episode.transcriptUrl ?: return
        val type = episode.transcriptType ?: return
        pendingPublisherLoad = false
        _state.update { it.copy(status = TranscriptStatus.LoadingPublisherTranscript) }
        val loaded = try {
            publisherTranscripts.load(url, type, languageOf(episode))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val reason = e.message ?: e.javaClass.simpleName
            DebugLog.w(
                "Transcription",
                "Publisher transcript from ${FeedUrls.forLog(url)} couldn't be loaded; showing the on-device one",
                e,
            )
            store.update(episode.id) {
                it.copy(
                    publisherError = reason,
                    publisherRetryAt = System.currentTimeMillis() + TranscriptSources.RETRY_AFTER_MS,
                )
            }
            store.get(episode.id)?.let { showTranscript(it) }
            if (_state.value.source == TranscriptSource.DEVICE && _state.value.status != TranscriptStatus.Done) {
                transcribeOnDevice()
            }
            return
        }
        store.replaceTranscript(episode.id, loaded.segments, TranscriptSource.PUBLISHER)
        store.update(episode.id) {
            it.copy(publisherEngine = loaded.engine, publisherError = null, publisherRetryAt = null, alignment = null)
        }
        DebugLog.i(
            "Transcription",
            "Using ${loaded.engine}: ${loaded.segments.size} segments from ${FeedUrls.forLog(url)}",
        )
        val updated = store.get(episode.id) ?: return
        showTranscript(updated)
        if (_state.value.sync == SyncState.Syncing) {
            if (!micPermissionMissing()) {
                syncTranscript(updated)
            } else {
                _state.update { it.copy(sync = SyncState.NeedsPermission) }
            }
        }
    }

    private suspend fun transcribeOnDevice() {
        val s = _state.value
        val episode = s.episode ?: return
        if (micPermissionMissing()) {
            DebugLog.i("Transcription", "Waiting for RECORD_AUDIO permission")
            _state.update { it.copy(status = TranscriptStatus.NeedsPermission) }
            return
        }

        prepareResume(episode.id, s.segments)
        _state.update { it.copy(status = TranscriptStatus.Preparing) }
        startTranscription(episode, resumeAfter(s.segments))
    }

    /** Drops any half-written last line, and clears a "complete" flag left by a failed run. */
    private suspend fun prepareResume(id: String, segments: List<TranscriptSegment>) {
        store.replaceTranscript(id, segments)
        store.update(id) { it.copy(transcriptComplete = false) }
    }

    private fun resumeAfter(segments: List<TranscriptSegment>) = ResumePoint(
        fromMs = segments.lastOrNull()?.endMs ?: 0L,
        nextSegmentIndex = segments.size,
        nextWordIndex = segments.sumOf { it.words.size },
    )

    /** Saves a transcription update for [id]: the engine, each new segment and completion. */
    private suspend fun persist(id: String, update: TranscriptionUpdate) {
        when (update) {
            is TranscriptionUpdate.Started -> store.update(id) { it.copy(transcriptEngine = update.engine) }

            is TranscriptionUpdate.Segment -> {
                store.appendSegment(id, update.segment)
                store.update(id) { it.copy(transcribedMs = update.processedMs) }
            }

            TranscriptionUpdate.Finished -> {
                store.update(id) { it.copy(transcriptComplete = true) }
                retranscribeQueue.update { it.finish(id) }
                viewModelScope.launch {
                    timeUntimed(id)
                    finishSpeakers(id)
                }
            }

            is TranscriptionUpdate.SpeakerState -> store.saveSpeakerState(id, update.snapshot)

            is TranscriptionUpdate.Voice -> store.appendVoice(id, update.voice)

            TranscriptionUpdate.DownloadingModel, is TranscriptionUpdate.Progress, is TranscriptionUpdate.Slow -> Unit
        }
    }

    /** Opens the first-use prompt for a Parakeet model, unless it was answered before or is open. */
    private fun offerParakeetModel(meanwhile: EngineDecision) {
        if (settings.current.askedParakeetModel || _state.value.modelOffer != null) return
        val caution = parakeet.highAccuracyCaution()
        _state.update {
            it.copy(
                modelOffer = ModelOffer(
                    caution,
                    withGeminiNano = meanwhile is EngineDecision.Advanced,
                ),
            )
        }
    }

    /** The user picked [model] in the first-use prompt or a note: download it and use it from the next transcription. */
    fun chooseParakeetModel(model: AsrModel) {
        parakeet.choose(model)
        _state.update { it.copy(modelOffer = null, engineNote = null) }
    }

    fun declineParakeetModel() {
        parakeet.decline()
        _state.update { it.copy(modelOffer = null) }
    }

    fun dismissEngineNote() {
        parakeet.dismissNotice()
        _state.update { it.copy(engineNote = null) }
    }

    private fun noteSlow(rtf: Double, engine: String) {
        val large = engine == ParakeetTranscriber.label(AsrModels.PARAKEET_LARGE)
        val text = UiText.of(
            if (large) R.string.player_slow_note_large else R.string.player_slow_note,
            PlayerText.oneDecimal(rtf),
        )
        _state.update { it.copy(engineNote = EngineNote(text, offersSmallerModel = large)) }
    }

    /**
     * Gives a phrase from a running transcription its speaker's name: one the user gave (it lasts
     * across restarts, #41), or a remembered voice of the podcast once the speaker has a few
     * phrases, so recurring hosts show by name early and the final pass rarely changes them.
     */
    private suspend fun renamed(episode: Episode, update: TranscriptionUpdate): TranscriptionUpdate {
        if (update !is TranscriptionUpdate.Segment) return update
        val label = update.segment.speaker ?: return update
        val number = SpeakerFinal.number(label)
        val centroid = number?.let { liveLabeling?.tracker?.centroid(it) }
        if (centroid != null) {
            SpeakerFinal.liveName(label, centroid.first, centroid.second, speakerNames, podcastVoices)?.let { name ->
                speakerNames = speakerNames.autoNamed(label, name, EpisodeSpeakers.SOURCE_VOICE)
                speakerPass.saveNames(episode, speakerNames)
                DebugLog.i("Speakers", "$label sounds like $name, remembered for this podcast")
                _state.update { it.copy(autoSpeakers = autoShown()) }
            }
        }
        val shown = speakerNames.shown(label)
        return if (shown == label) update else update.copy(segment = update.segment.copy(speaker = shown))
    }

    /**
     * The language model that reads introductions the rules missed (#77): Gemini Nano when it's on
     * and ready, else the downloaded on-device model the lookups would use, else none.
     */
    private suspend fun namingModel(): LanguageModel? {
        if (settings.current.useGeminiNano &&
            gemini.availability() == LanguageModel.Availability.AVAILABLE
        ) {
            return gemini
        }
        val onDevice = getApplication<Application>().container.onDeviceLookup
        return onDevice.forLookup(Languages.ENGLISH, settings.current.onDeviceLlm, chosenLlm())
    }

    /** Names on screen that the app put there itself, which the player lets the user reject. */
    private fun autoShown(): Set<String> = speakerNames.auto.keys.mapNotNull { speakerNames.names[it] }.toSet()

    /**
     * The final speaker pass once [id] is transcribed (#41): all phrase voices clustered again,
     * named from the publisher's speakers and the podcast's voices, shown if the episode is open.
     */
    private suspend fun finishSpeakers(id: String) {
        val episode = store.get(id) ?: return
        val model = speakerModels.file(settings.current.speakerModel)
        val publisher = publisherSpeakers(episode)
        val updated = try {
            speakerPass.finish(
                episode,
                model,
                publisher,
                ClusterSettings(centered = settings.current.debugCenterSpeakers),
                ::namingModel,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DebugLog.w("Speakers", "The final speaker pass for \"${episode.title}\" failed", e)
            null
        }
        if (_state.value.episode?.id != id) return
        speakerNames = speakerPass.names(episode)
        _state.update { it.copy(autoSpeakers = autoShown()) }
        if (updated != null && _state.value.source == TranscriptSource.DEVICE) showTranscript(episode)
    }

    /** The publisher transcript's speakers in audio time, when it names them and is in audio time. */
    private suspend fun publisherSpeakers(episode: Episode): List<TranscriptSegment> {
        if (episode.publisherEngine == null) return emptyList()
        val view = syncedView(episode, store.loadTranscript(episode.id, TranscriptSource.PUBLISHER))
        if (view.sync != null && view.sync !is SyncState.Synced) return emptyList()
        return view.segments.filter { it.speaker != null }
    }

    /**
     * Proper nouns from the episode's and its podcast's metadata (see [NameCorrector]); none for a
     * language name correction doesn't handle (#59).
     */
    private suspend fun namesFor(episode: Episode): List<String> {
        val language = languageOf(episode)
        if (!LanguageFeatures.nameCorrection(language)) {
            DebugLog.i("Transcription", LanguageFeatures.nameCorrectionReason(language))
            return emptyList()
        }
        val podcast = episode.podcastId?.let { getApplication<Application>().container.database.podcasts().get(it) }
        val texts = listOfNotNull(
            podcast?.title,
            podcast?.author,
            episode.title,
            FeedText.plain(episode.description),
            FeedText.plain(podcast?.description),
        )
        return withContext(Dispatchers.Default) { NameFixers.namesIn(texts, language) }
    }

    /**
     * Speaker labelling for a transcription of [episode] when it's turned on and its model is on the
     * device, continuing the speakers found before for a resumed transcription. The caller closes
     * the embedder.
     */
    private suspend fun speakerLabeling(episode: Episode): SpeakerLabeling? {
        val current = settings.current
        if (!current.speakerLabels) return null
        val model = speakerModels.file(current.speakerModel) ?: run {
            DebugLog.w("Speakers", "Speaker labels are on but the model isn't on the device; see Settings")
            return null
        }
        return try {
            val embedder = withContext(Dispatchers.Default) { SherpaSpeakerEmbedder(model) }
            val tracker = SpeakerTracker()
            store.loadSpeakerState(episode.id)?.let { tracker.restore(it) }
            DebugLog.i("Speakers", "Labelling speakers with ${model.name} (${tracker.count} known so far)")
            SpeakerLabeling(embedder, tracker)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DebugLog.w("Speakers", "Couldn't load the speaker model ${model.name}", e)
            null
        }
    }

    private val hasMicPermission: Boolean
        get() = getApplication<Application>()
            .checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** RECORD_AUDIO is missing and the engine that would run now needs it (ML Kit; Parakeet doesn't). */
    private suspend fun micPermissionMissing(): Boolean =
        !hasMicPermission && transcriber.decision(_state.value.language).needsRecordAudio

    /**
     * [episode]'s language (#59): its podcast's override, an opened file's own choice, the feed's
     * `<language>`, or the study language ([Languages.resolve]).
     */
    private suspend fun languageOf(episode: Episode): String {
        val podcast = episode.podcastId?.let { getApplication<Application>().container.database.podcasts().get(it) }
        return Languages.resolve(
            podcast?.languageOverride,
            episode.languageOverride,
            podcast?.language,
            settings.current.studyLanguage,
        )
    }

    /**
     * Sets the open file's language (#59), or the study language again with null. Podcasts set
     * theirs on the podcast page. Re-transcribe to redo a transcript in the new language.
     */
    fun setFileLanguage(language: String?) {
        val episode = _state.value.episode ?: return
        if (episode.podcastId != null) return
        viewModelScope.launch {
            store.update(episode.id) { it.copy(languageOverride = language) }
            val updated = store.get(episode.id) ?: return@launch
            val resolved = languageOf(updated)
            DebugLog.i("Library", "\"${episode.title}\" is now in $resolved")
            _state.update { it.copy(episode = updated, language = resolved) }
            startTranslation()
        }
    }

    fun setForeground(isForeground: Boolean) {
        foreground.value = isForeground
        if (!isForeground) cancelFindingHere()
        if (isForeground) getApplication<Application>().container.deviceSync.request("app in the foreground")
    }

    /**
     * While the app is in the foreground and the player isn't transcribing, transcribes the next
     * downloaded Up Next episodes (see [TranscribeAhead]), then the episodes queued for
     * re-transcription ([RetranscribeQueue]), which run even with transcribing ahead turned off
     * since the user asked for them. It stops as soon as the player needs the model, the app leaves
     * the foreground, a benchmark runs, or the episode is opened; progress is saved per phrase, so the player
     * continues where it stopped.
     */
    private suspend fun transcribeAhead() {
        val queue = store.observeQueue().map { list ->
            list.map {
                TranscribeAhead.Candidate(
                    id = it.id,
                    downloaded = it.uri != null,
                    needsTranscript = TranscribeAhead.needsTranscript(it.transcriptComplete, it.sourceFacts()),
                    needsSync = needsSync(it),
                )
            }
        }.distinctUntilChanged()
        val player = _state.map { it.episode?.id to it.status.isWorking }.distinctUntilChanged()
        val enabled = getApplication<Application>().container.settings.settings
            .map { it.transcribeAhead }.distinctUntilChanged()
        val paused = getApplication<Application>().container.transcriptionPause.paused
        val allowed = combine(foreground, claimed, paused) { isForeground, opening, benchmark ->
            isForeground && opening == null && !benchmark
        }
        val target = combine(queue, aheadFailed, player, enabled, retranscribeQueue.queue) {
                candidates,
                failed,
                (currentId, busy),
                on,
                redo,
            ->
            TranscribeAhead.next(candidates, currentId, busy, enabled = on, failed, redo)
        }
        combine(allowed, target) { ok, id -> id.takeIf { ok } }
            .distinctUntilChanged().collectLatest { id ->
                if (id == null || micPermissionMissing()) return@collectLatest
                if (retranscribeQueue.current.isPending(id)) resetTranscript(id)
                val episode = store.get(id) ?: return@collectLatest retranscribeQueue.update { it.finish(id) }
                _transcribingAhead.value = episode.id
                try {
                    if (needsSync(episode)) syncInBackground(episode) else transcribeInBackground(episode)
                } finally {
                    _transcribingAhead.value = null
                }
            }
    }

    /**
     * Stops the player's transcription or sync while a benchmark runs, and continues it afterwards
     * from what was saved, unless something else was started or another episode opened meanwhile.
     */
    private suspend fun pauseForBenchmarks() {
        var interrupted: String? = null
        getApplication<Application>().container.transcriptionPause.paused.collect { paused ->
            if (paused) {
                val job = transcription?.takeIf { it.isActive } ?: return@collect
                interrupted = _state.value.episode?.id
                DebugLog.i("Transcription", "Paused the player's transcription for a benchmark")
                job.cancelAndJoin()
            } else {
                val id = interrupted ?: return@collect
                interrupted = null
                if (_state.value.episode?.id != id || transcription?.isActive == true) return@collect
                DebugLog.i("Transcription", "Continuing the player's transcription after the benchmark")
                store.get(id)?.let { showTranscript(it) }
                resumeTranscriptionIfNeeded()
                syncIfNeeded()
            }
        }
    }

    /** The episode in the player goes first when it is queued for re-transcription. */
    private suspend fun retranscribeCurrentFirst() {
        combine(_state.map { it.episode?.id }.distinctUntilChanged(), retranscribeQueue.queue) { id, queue ->
            id?.takeIf { queue.isPending(it) }
        }.distinctUntilChanged().collect { id -> if (id != null) retranscribe(choose = false) }
    }

    /** A loaded publisher transcript that hasn't been synced with this download's audio yet. */
    private fun needsSync(episode: Episode): Boolean = episode.uri != null &&
        PublisherTranscript.isTimedByPublisher(episode.publisherEngine) && episode.alignment == null

    private suspend fun syncInBackground(episode: Episode) {
        try {
            syncTranscript(episode)
        } catch (e: CancellationException) {
            DebugLog.i("Sync", "Paused syncing \"${episode.title}\"")
            throw e
        } catch (e: Exception) {
            DebugLog.w("Sync", "Syncing \"${episode.title}\" failed", e)
            aheadFailed.update { it + episode.id }
        }
    }

    private suspend fun transcribeInBackground(episode: Episode) {
        val audio = episode.uri ?: return
        val segments = store.loadTranscript(episode.id)
        prepareResume(episode.id, segments)
        val resume = resumeAfter(segments)
        DebugLog.i("Transcription", "Transcribing \"${episode.title}\" ahead from ${resume.fromMs} ms")
        try {
            val speakers = speakerLabeling(episode)
            try {
                transcriber.transcribe(audio, resume, namesFor(episode), speakers, languageOf(episode))
                    .collect { persist(episode.id, it) }
            } finally {
                speakers?.embedder?.close()
            }
            DebugLog.i("Transcription", "Transcribed \"${episode.title}\" ahead of playback")
        } catch (e: CancellationException) {
            DebugLog.i("Transcription", "Paused transcribing \"${episode.title}\" ahead")
            throw e
        } catch (e: Exception) {
            DebugLog.w("Transcription", "Transcribing \"${episode.title}\" ahead failed", e)
            aheadFailed.update { it + episode.id }
            if (!retranscribeQueue.current.isEmpty) retranscribeQueue.update { it.finish(episode.id) }
        }
    }

    fun onMicPermissionResult(granted: Boolean) {
        DebugLog.i("Transcription", "RECORD_AUDIO permission granted=$granted")
        if (!granted && _state.value.sync == SyncState.NeedsPermission) return
        if (granted) {
            if (_state.value.sync == SyncState.NeedsPermission) _state.update { it.copy(sync = SyncState.Syncing) }
            viewModelScope.launch {
                resumeTranscriptionIfNeeded()
                syncIfNeeded()
            }
        } else {
            _state.update {
                it.copy(
                    status = TranscriptStatus.Failed(UiText.of(R.string.player_mic_denied)),
                )
            }
        }
    }

    fun retryTranscription() {
        if (_state.value.status is TranscriptStatus.Failed) {
            _state.update { it.copy(status = TranscriptStatus.Preparing) }
        }
        viewModelScope.launch { resumeTranscriptionIfNeeded() }
    }

    /**
     * After on-device transcription failed with [error]: shows the untimed publisher transcript as
     * text when that's what the episode was waiting for and nothing here can recognize speech.
     */
    private suspend fun untimedFallback(episode: Episode, error: TranscriptionError): Boolean {
        val untimed = episode.transcriptUrl == null && episode.textTranscriptUrl != null
        val chosen = TranscriptSource.of(episode.transcriptSource)
        if (!untimed || chosen == TranscriptSource.DEVICE) return false
        val outcome = PublisherFallback.decide(
            timed = false,
            recognizerAvailable = !PublisherFallback.meansNoRecognizer(error),
            failed = true,
        )
        return outcome == PublisherFallback.Outcome.TEXT_ONLY && showTextOnly(episode)
    }

    private fun startTranscription(episode: Episode, resume: ResumePoint) {
        val audio = episode.uri ?: return
        transcription = viewModelScope.launch {
            var totalMs = episode.durationMs
            var engine = ""
            val speakers = speakerLabeling(episode)
            try {
                liveLabeling = speakers
                transcriber.transcribe(audio, resume, namesFor(episode), speakers, languageOf(episode)).collect { raw ->
                    val update = renamed(episode, raw)
                    persist(episode.id, update)
                    when (update) {
                        TranscriptionUpdate.DownloadingModel ->
                            _state.update { it.copy(status = TranscriptStatus.DownloadingModel) }

                        is TranscriptionUpdate.Started -> {
                            if (update.totalMs > 0) totalMs = update.totalMs
                            engine = update.engine
                            _state.update {
                                it.copy(
                                    episode = it.episode?.copy(transcriptEngine = engine),
                                    status = TranscriptStatus.Transcribing(resume.fromMs, totalMs, engine),
                                )
                            }
                        }

                        is TranscriptionUpdate.Segment -> {
                            _state.update {
                                it.copy(
                                    segments = it.segments + update.segment,
                                    words = it.words + update.segment.words,
                                )
                            }
                        }

                        is TranscriptionUpdate.Progress -> _state.update {
                            it.copy(
                                status = TranscriptStatus.Transcribing(
                                    update.processedMs,
                                    totalMs,
                                    engine,
                                    update.stats,
                                ),
                            )
                        }

                        TranscriptionUpdate.Finished -> _state.update { it.copy(status = TranscriptStatus.Done) }

                        is TranscriptionUpdate.Slow -> noteSlow(update.realTimeFactor, engine)

                        is TranscriptionUpdate.Voice -> Unit

                        is TranscriptionUpdate.SpeakerState -> Unit
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DebugLog.e("Transcription", "Failed", e)
                if (!(e is TranscriptionException && untimedFallback(episode, e.error))) {
                    _state.update { it.copy(status = TranscriptStatus.Failed(PlayerText.failure(e))) }
                }
            } finally {
                liveLabeling = null
                speakers?.embedder?.close()
            }
        }
    }

    // ---- Playback ----

    /**
     * Keeps the on-device lookup model loaded while the card is open, unless playback is about to
     * reach the end of what is transcribed ([LookupHold]).
     */
    private suspend fun holdLookupModel() {
        val hold = getApplication<Application>().container.onDeviceLookup.hold
        hold.leadMs = {
            val s = _state.value
            (s.status as? TranscriptStatus.Transcribing)?.takeIf { s.isPlaying }
                ?.let { LookupHold.lead(it.processedMs, s.positionMs, s.speed) }
        }
        try {
            _state.map { it.lookup != null }.distinctUntilChanged().collect(hold::cardOpen)
        } finally {
            hold.cardOpen(false)
            hold.leadMs = { null }
        }
    }

    /**
     * While playing: publish the position every 50 ms and enforce the phrase loop. The playback
     * service saves the position and marks the episode played.
     */
    private suspend fun trackPlayback() {
        _state.map { it.isPlaying }.distinctUntilChanged().collectLatest { playing ->
            while (playing) {
                val player = player ?: break
                val pos = player.currentPosition
                val s = _state.value
                val loop = s.loopSegment?.takeIf { !clipPlaying }?.let { s.timedSegments.getOrNull(it) }
                if (loop != null && (pos >= loop.endMs || pos < loop.startMs - 500)) {
                    player.seekTo(loop.startMs)
                    _state.update { it.copy(positionMs = loop.startMs) }
                } else {
                    _state.update { it.copy(positionMs = pos) }
                }
                delay(50)
            }
        }
    }

    private val position: Long get() = player?.currentPosition ?: _state.value.positionMs

    /** "As said here" is playing a word's span; the phrase loop waits for it. */
    private var clipPlaying = false
    private var clipJob: Job? = null
    private val voice = StandardVoice(app)

    /**
     * Plays the looked-up words as said in the episode (#65), then back to where playback was,
     * playing or paused as before. The phrase loop is left alone. Where the transcript's times are
     * estimated, the words are looked for first ([ClipFinder]), and what `LookupAudio.clip` guessed
     * plays if they aren't found; playback goes on during the search, so where to return to is only
     * read when the clip starts.
     */
    fun playAsSaidHere() {
        val request = _state.value.lookup?.top?.request ?: return
        val estimated = request.clip ?: return
        val player = player ?: return
        if (clipJob?.isActive == true) return
        clipJob = viewModelScope.launch {
            val clip = request.search?.let { findHere(it) } ?: estimated
            val wasPlaying = player.isPlaying
            val back = player.currentPosition
            clipPlaying = true
            try {
                player.seekTo(clip.first)
                player.play()
                val deadline = System.currentTimeMillis() + (clip.last - clip.first) + CLIP_GRACE_MS
                while (player.currentPosition < clip.last && System.currentTimeMillis() < deadline) delay(CLIP_POLL_MS)
            } finally {
                player.pause()
                player.seekTo(back)
                if (wasPlaying) player.play()
                clipPlaying = false
            }
        }
    }

    private val clipFinder = ClipFinder(viewModelScope, Logger.debugLog("Lookup")) {
        val audio = _state.value.episode?.uri
        val model = parakeet.installed()
        if (audio == null || model == null) null else ParakeetRangeRecognizer(app, parakeet.engine, model, audio)
    }

    private suspend fun findHere(search: ClipSearch): LongRange? {
        _state.update { it.copy(findingHere = true) }
        val found = clipFinder.find(search)
        _state.update { it.copy(findingHere = false) }
        return found
    }

    /** Stops a running search, so nothing plays after its card is gone; a clip already playing finishes. */
    private fun cancelFindingHere() {
        if (!_state.value.findingHere) return
        clipJob?.cancel()
        _state.update { it.copy(findingHere = false) }
    }

    /** Speaks the looked-up words in a standard voice of their language (#65). */
    fun speakStandard() {
        val request = _state.value.lookup?.top?.request ?: return
        viewModelScope.launch {
            val result = voice.speak(request.expression, request.source.code)
            _state.update {
                it.copy(
                    lookupNote = when (result) {
                        StandardVoice.Result.SPOKEN -> null
                        StandardVoice.Result.NO_VOICE -> LookupNote.InstallVoice(request.source.code)
                        StandardVoice.Result.NO_ENGINE -> LookupNote.NoTtsEngine
                    },
                )
            }
        }
    }

    /** Downloads the dictionary pack the first lookup offered (#50, #65). */
    fun acceptDictionaryOffer() {
        val pack = _state.value.dictionaryOffer ?: return
        settings.update { it.copy(offeredDictionary = true) }
        _state.update { it.copy(dictionaryOffer = null) }
        val app = getApplication<Application>()
        app.container.appScope.launch { app.container.dictionaries.download(pack.id) }
    }

    /** The dictionary packs' download states, for the lookup card's download and its progress. */
    val dictionaryStates: StateFlow<Map<String, ModelState>> =
        getApplication<Application>().container.dictionaries.states

    /**
     * Downloads the lookup card's missing dictionary pack (in the app's scope, so leaving the
     * player doesn't stop it) and looks the card's words up again once it's installed.
     */
    fun downloadPack(pack: DictionaryPackInfo) {
        val app = getApplication<Application>()
        settings.update { it.copy(offeredDictionary = true) }
        _state.update { it.copy(dictionaryOffer = null) }
        val dictionaries = app.container.dictionaries
        val download = app.container.appScope.async { dictionaries.download(pack.id) }
        viewModelScope.launch {
            try {
                download.await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DebugLog.w("Lookup", "${pack.name} download failed", e)
                return@launch
            }
            val stack = _state.value.lookup ?: return@launch
            val card = stack.top
            if (pack.id in dictionaries.installed() && card.missingPack?.id == pack.id) {
                DebugLog.i("Lookup", "${pack.name} installed; looking \"${card.request.expression}\" up again")
                lookUp(card.request) { again -> stack.back()?.push(again) ?: LookupStack.of(again) }
            }
        }
    }

    fun dismissDictionaryOffer() {
        settings.update { it.copy(offeredDictionary = true) }
        _state.update { it.copy(dictionaryOffer = null) }
    }

    /** Whether Pause to repeat is on (#66); the playback service does the pausing. */
    val shadowing: StateFlow<Boolean> = settings.settings
        .map { it.shadowing }
        .stateIn(viewModelScope, SharingStarted.Eagerly, settings.current.shadowing)

    /** Pause to repeat has paused after a phrase and will go on by itself. */
    val repeatGap: StateFlow<Boolean> = nowPlaying.repeatGap

    fun toggleShadowing() {
        val on = !settings.current.shadowing
        DebugLog.i("Shadowing", "Pause to repeat turned ${if (on) "on" else "off"} in the player")
        settings.update { it.copy(shadowing = on) }
    }

    /** On-device lookup models' download states, for the card's offer (#43). */
    val llmStates: StateFlow<Map<String, ModelState>> = app.container.llmModels.states

    /**
     * Downloads the model the card offered (#43). A first-use offer also makes it the chosen
     * general model; then the word on the card is looked up again, now explained by it.
     */
    fun acceptLlmOffer() {
        val offer = _state.value.llmOffer ?: return
        if (offer is LlmChoice.Offer.FirstUse && settings.current.onDeviceLlmModel.isEmpty()) {
            settings.update { it.copy(onDeviceLlmModel = offer.model.id) }
        }
        val container = getApplication<Application>().container
        container.appScope.launch {
            try {
                container.llmModels.download(offer.model)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DebugLog.w("Lookup", "Couldn't download ${offer.model.name}", e)
                return@launch
            }
            withContext(Dispatchers.Main) {
                _state.update { it.copy(llmOffer = null) }
                val stack = _state.value.lookup ?: return@withContext
                lookUp(stack.top.request) { card -> stack.back()?.push(card) ?: LookupStack.of(card) }
            }
        }
    }

    /** Declines the card's model offer for good ([LlmChoice.declineKey]). */
    fun dismissLlmOffer() {
        val offer = _state.value.llmOffer ?: return
        settings.update { it.copy(declinedLlmOffers = it.declinedLlmOffers + LlmChoice.declineKey(offer)) }
        _state.update { it.copy(llmOffer = null) }
    }

    private val totalMemory: Long by lazy {
        val info = ActivityManager.MemoryInfo()
        getApplication<Application>().getSystemService(ActivityManager::class.java).getMemoryInfo(info)
        info.totalMem
    }

    /** The general on-device model: the user's choice, or the one advised for this device. */
    private fun chosenLlm(): String = settings.current.onDeviceLlmModel.ifEmpty {
        LlmChoice.advise(totalMemory).model.id
    }

    /**
     * Offers an on-device model on the card (#43) when the beta is on and Gemini Nano won't
     * explain this lookup: the general model at first use, then a better one for the lookup's
     * language if the catalogue has one. English looked up in Japanese on a device without Gemini
     * Nano is offered the model that translates its sentence instead (#93). Never a silent switch.
     */
    private fun offerLlm(request: LookupRequest) {
        val s = settings.current
        if (!s.onDeviceLlm) return
        val container = getApplication<Application>().container
        viewModelScope.launch {
            val translates = SentenceTranslation.appliesTo(request) && container.onDeviceLookup.canTranslate &&
                !SentenceTranslation.hasGemini(gemini)
            if (translates) {
                val offer = LlmChoice.offerTranslator(container.llmModels.installed(), s.declinedLlmOffers)
                _state.update { it.copy(llmOffer = offer) }
                return@launch
            }
            val geminiAnswers = s.useGeminiNano &&
                runCatching { gemini.availability() }.getOrNull().let {
                    it != null &&
                        it != LanguageModel.Availability.UNAVAILABLE
                }
            if (geminiAnswers) return@launch
            val installed = container.llmModels.installed()
            val offer = LlmChoice.offer(
                request.source.code,
                s.onDeviceLlmModel.ifEmpty { null },
                LlmChoice.advise(totalMemory).model,
                installed,
                s.declinedLlmOffers,
            )
            _state.update { it.copy(llmOffer = offer) }
        }
    }

    /**
     * Frees memory before the top lookup goes to Gemini (#89), then runs [then], which opens it:
     * an unfinished answer is stopped and waited for (so the on-device model's native generation
     * has ended), its card says "Asked Gemini", and the on-device model and an idle Parakeet are
     * released ([GeminiHandoffPlan]). A new lookup loads the model again as usual.
     */
    fun handOffLookup(then: () -> Unit) {
        cancelFindingHere()
        val plan = GeminiHandoffPlan.of(_state.value.lookup?.top?.status)
        viewModelScope.launch {
            if (plan.stopAnswer) {
                lookupJob?.cancelAndJoin()
                updateLookup { it.handOff() }
            }
            val container = getApplication<Application>().container
            val released = if (plan.releaseOnDeviceModel) container.onDeviceLookup.release("asked Gemini") else null
            if (plan.releaseIdleParakeet) container.parakeet.engine.onBackground()
            DebugLog.i("AskGemini", plan.describe(released))
            then()
        }
    }

    /** Pauses playback, e.g. before handing a lookup to Gemini (#89). */
    fun pause() {
        player?.pause()
    }

    fun togglePlay() {
        val player = player ?: return
        if (player.isPlaying) player.pause() else player.play()
    }

    fun rewind(ms: Long) = seekTo((position - ms).coerceAtLeast(0L))

    /** Seek bar: jumps to [ms]; an active phrase loop moves to the phrase there (or ends between phrases). */
    fun seek(ms: Long) {
        clearSelection()
        _state.update { s ->
            val timed = s.timedSegments
            val target = activeSegmentIndex(timed, ms).takeIf { it >= 0 && ms < timed[it].endMs }
            s.copy(loopSegment = s.loopSegment?.let { target })
        }
        seekTo(ms)
    }

    fun setSpeed(speed: Float) {
        player?.setPlaybackSpeed(speed)
        _state.update { it.copy(speed = speed) }
    }

    private fun seekTo(ms: Long) {
        player?.seekTo(ms)
        _state.update { it.copy(positionMs = ms) }
    }

    /** Tap on a word: jump there and play. Selecting is long-press and drag ([startSelection]). */
    fun onWordTap(word: TranscriptWord) {
        if (_state.value.textOnly) return
        _state.update { s -> s.copy(loopSegment = s.loopSegment?.let { word.segmentIndex }) }
        seekTo(word.startMs)
        player?.play()
    }

    /** Back to the start of the current phrase, or to the previous one if already near its start. */
    fun previousPhrase() {
        if (_state.value.textOnly) return
        PhraseNavigation.previous(_state.value.segments, position)?.let(::goToSegment) ?: seekTo(0L)
    }

    fun nextPhrase() {
        PhraseNavigation.next(_state.value.timedSegments, position)?.let(::goToSegment)
    }

    private fun goToSegment(i: Int) {
        val segment = _state.value.segments[i]
        _state.update { s -> s.copy(loopSegment = s.loopSegment?.let { i }) }
        seekTo(segment.startMs)
    }

    fun toggleLoop() {
        _state.update { s ->
            if (s.loopSegment != null) {
                s.copy(loopSegment = null)
            } else {
                val i = activeSegmentIndex(s.timedSegments, position)
                if (i < 0) s else s.copy(loopSegment = i)
            }
        }
    }

    // ---- Lookup ----

    fun startSelection(word: TranscriptWord) {
        setSelection(WordSelection.start(word.index))
    }

    /** The finger moved over [index] while dragging after a long-press. */
    fun dragSelection(index: Int) {
        setSelection(wordSelection?.dragTo(index))
    }

    private fun setSelection(selection: WordSelection?) {
        wordSelection = selection
        _state.update { it.copy(selection = selection?.range) }
    }

    fun clearSelection() = setSelection(null)

    fun explainSelection() {
        val s = _state.value
        val range = s.selection ?: return
        player?.pause()
        val request = SelectionLookup.request(
            range,
            s.words,
            s.segments,
            s.episode?.let { it.title to it.description },
            s.language,
            answer = LookupLanguage.of(settings.current.lookupLanguage),
            times = if (s.textOnly) null else WordTimes.of(s.transcriptLabel),
        )
        lookUp(request) { LookupStack.of(it) }
    }

    /**
     * Asks the top card again in [language]. On the first card, from the transcript, this is
     * also remembered for the next lookups; cards looked up from an answer don't change the setting.
     */
    fun setLookupLanguage(language: LookupLanguage) {
        val stack = _state.value.lookup ?: return
        if (!stack.canGoBack) settings.update { it.copy(lookupLanguage = language.code) }
        val offers = DictionaryOffer.packsForChoice(
            language.code,
            listOf(_state.value.language),
            getApplication<Application>().container.dictionaries.installed(),
            settings.current.declinedDictionaries,
        )
        _state.update { it.copy(packOffers = offers) }
        val request = stack.top.request.copy(answer = language)
        lookUp(request) { card -> stack.back()?.push(card) ?: LookupStack.of(card) }
    }

    /** "Download" on the first pack the lookup-language choice offered (#82); the card looks up again once it's in. */
    fun acceptPackOffer() {
        val pack = _state.value.packOffers.firstOrNull() ?: return
        _state.update { it.copy(packOffers = it.packOffers.drop(1)) }
        downloadPack(pack)
    }

    /** "Not now" on the first offered pack: remembered, so choosing a lookup language doesn't ask again. */
    fun declinePackOffer() {
        val pack = _state.value.packOffers.firstOrNull() ?: return
        settings.update { it.copy(declinedDictionaries = it.declinedDictionaries + pack.id) }
        _state.update { it.copy(packOffers = it.packOffers.drop(1)) }
    }

    /** Long-press on word [word] of answer line [line]: starts a selection there. */
    fun startAnswerSelection(line: Int, word: Int) = updateLookup { it.select(line, word) }

    fun dragAnswerSelection(line: Int, word: Int) = updateLookup { it.dragTo(line, word) }

    fun clearAnswerSelection() = updateLookup { it.clearSelection() }

    /** Looks up the words selected in the answer, as a new card on top. */
    fun lookUpAnswerSelection() {
        val stack = _state.value.lookup ?: return
        val request = stack.nestedRequest() ?: return
        lookUp(request) { stack.push(it) }
    }

    /** Back to the card below; cancels the top card's lookup if it is still running. */
    private var chipJob: Job? = null

    /**
     * Switches the top card's 📖 section to chip [index] of its selection (#87): a local dictionary
     * lookup, so it's quick, and the model's answer below isn't asked again.
     */
    fun chooseDictionaryChip(index: Int) {
        val stack = _state.value.lookup ?: return
        val request = stack.top.request
        val dictionary = (stack.top.status as? LookupStatus.Answer)?.sections
            ?.firstNotNullOfOrNull { it as? AnswerSection.Dictionary } ?: return
        val chip = dictionary.chips.getOrNull(index)?.takeIf { it.hasEntry && index != dictionary.selected } ?: return
        chipJob?.cancel()
        chipJob = viewModelScope.launch {
            val card = lookups.dictionaryCard(request, chip) ?: return@launch
            val withWords = withContext(Dispatchers.Default) { listOf(card).sectionsWithWords(WORD_BREAKER) }.single()
            val shown = (withWords as AnswerSection.Dictionary).copy(
                chips = dictionary.chips,
                selected = index,
                switched = true,
            )
            updateLookup { it.withDictionary(request, shown) }
        }
    }

    fun lookupBack() {
        val back = _state.value.lookup?.back() ?: return
        cancelFindingHere()
        lookupJob?.cancel()
        _state.update { it.copy(lookup = back) }
    }

    /** Back to the card at [index] of the trail. */
    fun lookupBackTo(index: Int) {
        val stack = _state.value.lookup ?: return
        if (index >= stack.cards.lastIndex) return
        cancelFindingHere()
        lookupJob?.cancel()
        _state.update { it.copy(lookup = stack.backTo(index)) }
    }

    private fun updateLookup(change: (LookupStack) -> LookupStack) {
        _state.update { s -> s.lookup?.let { s.copy(lookup = change(it)) } ?: s }
    }

    /**
     * [request] with the words' dictionary forms and the reading for a Japanese expression (#61,
     * #62), for transcript selections and lookups from an answer alike.
     */
    private suspend fun withJapaneseForms(request: LookupRequest): LookupRequest {
        if (request.source.code != Languages.JAPANESE || request.forms.isNotEmpty()) return request
        val forms = withContext(Dispatchers.Default) { JapaneseWords.words(request.expression).flatMap { it.forms } }
        return request.copy(forms = forms, reading = JapaneseReading.of(request.expression, forms))
    }

    /**
     * Shows a card for [original], placed by [place], and streams its answer into it. Only one
     * lookup runs at a time: a new one cancels the previous, as does going back or closing the sheet.
     * The card shows at once; its Japanese forms ([withJapaneseForms]) follow from the tokenizer,
     * which runs off the main thread because its first use loads its dictionary for seconds.
     */
    private fun lookUp(original: LookupRequest, place: (LookupCard) -> LookupStack) {
        cancelFindingHere()
        val installed = getApplication<Application>().container.dictionaries.installed()
        val missingPack = DictionaryOffer.packFor(original.source.code, original.answer.code, installed)
        if (!settings.current.offeredDictionary && missingPack != null) {
            _state.update { it.copy(dictionaryOffer = missingPack) }
        }
        _state.update { it.copy(lookupNote = null) }
        offerLlm(original)
        lookupJob?.cancel()
        _state.update {
            it.copy(lookup = place(LookupCard(original, LookupStatus.Loading, missingPack = missingPack)))
        }
        lookupJob = viewModelScope.launch {
            val request = withJapaneseForms(original)
            if (request != original) updateLookup { it.withRequest(original, request) }
            try {
                val current = settings.current
                val geminiPath = AnswerPath.forGemini(current.debugGeminiPath, request.answer)
                lookups.lookUp(request, geminiPath, SensePickSetting.of(current.debugSensePick)).collect { update ->
                    updateLookup(lookupUpdates.change(request, update))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DebugLog.e("Lookup", "Failed", e)
                updateLookup(lookupUpdates.failed(request, e))
            }
        }
    }

    /** Opens [episode] and plays it from [positionMs], e.g. from a chapter on the episode page. */
    fun playEpisodeFrom(episode: Episode, positionMs: Long) {
        if (episode.uri == null) return
        viewModelScope.launch {
            val opened = store.markOpened(episode.id) ?: return@launch
            open(opened, autoPlay = false)
            playFrom(positionMs)
        }
    }

    /** Jump to [positionMs] and play, e.g. from a "no speech" gap row. */
    fun playFrom(positionMs: Long) {
        clearSelection()
        seekTo(positionMs)
        player?.play()
    }

    /**
     * Throws the on-device transcript away and transcribes the episode again from the start; the
     * publisher's, if any, stays as it is. [choose] also switches the episode to the on-device
     * transcript, as the player's Re-transcribe on device does; the re-transcription queue doesn't.
     */
    fun retranscribe(choose: Boolean = true) {
        val episode = _state.value.episode ?: return
        DebugLog.i("Transcription", "Re-transcribe \"${episode.title}\" requested")
        viewModelScope.launch {
            if (!choose && _state.value.source == TranscriptSource.PUBLISHER) {
                resetTranscript(episode.id)
                return@launch
            }
            // Wait for the running job to stop so it can't append to the file we're clearing.
            transcription?.cancelAndJoin()
            wordSelection = null
            translationJob?.cancelAndJoin()
            resetTranscript(episode.id)
            if (choose) store.update(episode.id) { it.copy(transcriptSource = TranscriptSource.DEVICE.key) }
            timeMap = null
            _state.update {
                it.copy(
                    episode = it.episode?.let { e ->
                        if (choose) e.copy(transcriptSource = TranscriptSource.DEVICE.key) else e
                    },
                    segments = emptyList(),
                    words = emptyList(),
                    loopSegment = null,
                    selection = null,
                    status = TranscriptStatus.Preparing,
                    source = TranscriptSource.DEVICE,
                    sync = null,
                    adsBefore = emptyMap(),
                    publisherNote = null,
                )
            }
            startTranslation()
            resumeTranscriptionIfNeeded()
        }
    }

    /**
     * Throws an episode's transcript away, with its translations and speaker labels, so it is
     * transcribed again on the device. The player's Re-transcribe and the re-transcription queue
     * share this, so both reset exactly the same things.
     */
    private suspend fun resetTranscript(id: String) {
        retranscribeQueue.update { it.start(id) }
        store.resetDeviceTranscript(id)
        DebugLog.i("Transcription", "Reset the transcript of $id to transcribe it again")
    }

    // ---- Benchmark (debug builds bundle the synthetic test podcast) ----

    /** True when this build bundles the test podcast from scripts/test-podcast (debug builds, once generated). */
    val hasTestPodcast: Boolean = runCatching {
        app.assets.list("")?.contains(GroundTruth.AUDIO_ASSET) == true
    }.getOrDefault(false)

    private val testPodcastFile: File get() = File(getApplication<Application>().filesDir, GroundTruth.AUDIO_ASSET)

    /** Copies the bundled test podcast to app storage and opens it like any other episode. */
    fun openTestPodcast() {
        viewModelScope.launch {
            val file = testPodcastFile
            withContext(Dispatchers.IO) {
                getApplication<Application>().assets.open(GroundTruth.AUDIO_ASSET).use { input ->
                    file.outputStream().use { input.copyTo(it) }
                }
            }
            DebugLog.i("Benchmark", "Opening test podcast ${file.length() / 1024} KiB")
            open(store.openOrCreate(file.toUri()), autoPlay = true)
        }
    }

    /**
     * The debug Speaker report (#41) for the episode in the player: needs its audio, the speaker
     * model, and a publisher transcript in audio time that names speakers. The result goes to the
     * debug log.
     */
    fun speakerReport() {
        val episode = _state.value.episode
        viewModelScope.launch {
            if (episode == null) {
                DebugLog.w("Speakers", "Speaker report: open an episode with a publisher transcript first")
                return@launch
            }
            episode.podcastId?.let { podcastId ->
                val podcast = store.podcastTitle(podcastId) ?: episode.title
                DebugLog.i("Speakers", SpeakerReport.naming(podcast, store.namingEntries(podcastId)))
            }
            val model = speakerModels.file(settings.current.speakerModel)
            val publisher = publisherSpeakers(store.get(episode.id) ?: episode)
            when {
                model == null -> DebugLog.w("Speakers", "Speaker report: download the speaker model in Settings first")

                else -> {
                    if (publisher.isEmpty()) {
                        DebugLog.i(
                            "Speakers",
                            "Speaker report: no publisher speakers in audio time yet, so it shows similarities and " +
                                "cluster counts only (a Changelog episode is scored once its transcript is timed)",
                        )
                    }
                    DebugLog.i("Speakers", "Speaker report: embedding the first 20 minutes of \"${episode.title}\"…")
                    try {
                        DebugLog.i("Speakers", SpeakerReportRunner(getApplication()).run(episode, model, publisher))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        DebugLog.w("Speakers", "Speaker report failed", e)
                    }
                }
            }
        }
    }

    /** Logs how the open episode's phrases go to the translator ([TranslationPlan.inputReport]); local only. */
    fun translationInputReport() {
        val s = _state.value
        if (s.segments.isEmpty()) {
            DebugLog.w("Translation", "No transcript open")
            return
        }
        viewModelScope.launch {
            val report = withContext(Dispatchers.Default) { TranslationPlan.inputReport(s.segments, s.language) }
            DebugLog.i("Translation", report)
        }
    }

    /** Compares the test podcast's saved transcript with its ground truth and writes the result to the debug log. */
    fun timingReport() {
        viewModelScope.launch {
            val app = getApplication<Application>()
            val truth = withContext(Dispatchers.IO) {
                GroundTruth.parse(app.assets.open(GroundTruth.TRUTH_ASSET).bufferedReader().use { it.readText() })
            }
            val segments = store.loadTranscript(store.idFor(testPodcastFile.toUri()))
            if (segments.isEmpty()) {
                DebugLog.w("Benchmark", "No transcript yet: open the test podcast and let it transcribe first")
                return@launch
            }
            DebugLog.i("Benchmark", TimingReport.compute(truth, segments).format())
        }
    }

    /**
     * Renames a speaker throughout this episode's transcript, e.g. "Speaker 1" to a real name. On
     * the on-device transcript the name lasts (#41): phrases transcribed later get it too, and the
     * podcast remembers the voice for its next episodes.
     */
    fun renameSpeaker(from: String, to: String) {
        val episode = _state.value.episode ?: return
        val renamed = renameSpeaker(_state.value.segments, from, to)
        if (renamed == _state.value.segments) return
        if (_state.value.source == TranscriptSource.DEVICE) {
            speakerNames = speakerNames.named(speakerNames.labelOf(from), to.trim())
            viewModelScope.launch { speakerPass.rename(episode, from, to, renamed) }
        }
        _state.update { it.copy(segments = renamed, autoSpeakers = autoShown()) }
        viewModelScope.launch {
            val source = _state.value.source
            val saved = if (timeMap != null) {
                renameSpeaker(store.loadTranscript(episode.id, source), from, to)
            } else {
                renamed
            }
            store.replaceTranscript(episode.id, saved, source)
            DebugLog.i("Transcription", "Renamed speaker \"$from\" to \"${to.trim()}\"")
        }
    }

    /** "Not this person": [shown] was named automatically and wrongly; it goes back to its label for good. */
    fun rejectSpeakerName(shown: String) {
        val episode = _state.value.episode ?: return
        val label = speakerNames.labelOf(shown)
        if (label == shown) return
        speakerNames = speakerNames.rejectedName(label, shown)
        val relabelled = renameSpeaker(_state.value.segments, shown, label)
        _state.update { it.copy(segments = relabelled, autoSpeakers = autoShown()) }
        viewModelScope.launch {
            speakerPass.reject(episode, shown, relabelled)
            store.replaceTranscript(episode.id, relabelled)
        }
    }

    /** Closes the lookup sheet; the words it was opened for stop being selected. */
    fun dismissLookup() {
        cancelFindingHere()
        lookupJob?.cancel()
        clearSelection()
        _state.update { it.copy(lookup = null) }
    }

    /** Playback keeps going in the service; only this screen's connection to it ends. */
    override fun onCleared() {
        nowPlaying.playerOnScreen.value = false
        voice.shutdown()
        transcription?.cancel()
        player?.removeListener(listener)
        MediaController.releaseFuture(controllerFuture)
    }

    private companion object {
        const val MAX_LOGGED_CORRECTIONS = 50

        /**
         * Words in lookup answers: the transcript's Japanese words for Japanese (#61), ICU's otherwise.
         * Runs off the main thread: the first Japanese answer after an English episode loads the
         * tokenizer's dictionary (seconds on a phone), which on the main thread froze the app.
         */
        val WORD_BREAKER = WordBreaker { text, language ->
            if (Words.unspaced(language)) JapaneseWords.ranges(text) else IcuWordBreaker.words(text, language)
        }

        const val CLIP_POLL_MS = 30L
        const val CLIP_GRACE_MS = 1_500L

        /** The debug switch's "ten times slower", for trying the speed note on a fast device. */
        const val DEBUG_SLOW_FACTOR = 10.0
    }
}
