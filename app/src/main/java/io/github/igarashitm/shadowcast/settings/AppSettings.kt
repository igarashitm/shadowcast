package io.github.igarashitm.shadowcast.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import io.github.igarashitm.shadowcast.asr.Engine
import io.github.igarashitm.shadowcast.data.QueueMode
import io.github.igarashitm.shadowcast.feed.ShowFilters
import io.github.igarashitm.shadowcast.speaker.ModelChoice
import io.github.igarashitm.shadowcast.transcript.Shadowing
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The engine setting for someone who had "Use Gemini Nano if available" set to [usedGeminiNano] (#30). */
fun migratedEngine(usedGeminiNano: Boolean): Engine = if (usedGeminiNano) Engine.AUTOMATIC else Engine.ML_KIT_BASIC

/** App-wide preferences. Defaults favor battery and data: feeds are tiny, audio waits for Wi-Fi. */
data class Settings(
    val refreshHours: Int = 6,
    val refreshUnmeteredOnly: Boolean = false,
    val downloadUnmeteredOnly: Boolean = true,
    /** Maximum space for downloads, or null for no limit. */
    val storageLimitGb: Int? = null,
    /** Remove downloads this many days after the episode was played, or null to keep them. */
    val deletePlayedAfterDays: Int? = null,
    /** New downloads join the end of Up Next. */
    val queueNewDownloads: Boolean = true,
    /** Where a newly subscribed podcast's downloads join Up Next (#78); each podcast can change its own. */
    val newPodcastQueueMode: QueueMode = QueueMode.End,
    /** When an episode ends, play the next one in Up Next (a phrase loop never reaches the end). */
    val continueWithQueue: Boolean = true,
    /**
     * Pause to repeat (#66): pause after each phrase to repeat it out loud, then go on.
     * "Shadowing" here is the user-facing "Pause to repeat".
     */
    val shadowing: Boolean = false,
    val shadowingGap: Shadowing.Gap = Shadowing.Gap.SAME,
    /** Play each phrase twice before its gap. */
    val shadowingTwice: Boolean = false,
    /** A short, quiet tone when a gap starts, so the pause sounds intentional. */
    val shadowingTone: Boolean = false,
    /**
     * Use Gemini Nano for word lookups where the device has it. Off behaves like a device without
     * it, to try that experience on a Pixel. Speech recognition has its own [engine] setting (#40).
     */
    val useGeminiNano: Boolean = true,
    /**
     * Which engine transcribes (#40). It replaced "Use Gemini Nano if available", which also chose
     * Advanced recognition: on became Automatic, off became ML Kit Basic.
     */
    val engine: Engine = Engine.AUTOMATIC,
    /** The Parakeet model the user chose ([AsrModel.id]), or empty before they chose one. */
    val parakeetModel: String = "",
    /** The first-use prompt to download a Parakeet model was answered (or dismissed); don't ask again. */
    val askedParakeetModel: Boolean = false,
    /** Debug: count Parakeet as ten times slower, to try the speed note on a fast device. */
    val debugSlowParakeet: Boolean = false,
    /** Check dictpack about monthly (Wi-Fi only) and update the installed dictionary packs (#50). */
    val dictionaryAutoUpdate: Boolean = true,
    /** The first lookup offered a dictionary download; don't offer it again (Settings has it). */
    val offeredDictionary: Boolean = false,
    /**
     * Bilingual dictionary packs the user answered "Not now" to when choosing a lookup language
     * (#82); that offer isn't made again for them. The lookup card still shows the pack quietly.
     */
    val declinedDictionaries: Set<String> = emptySet(),
    /**
     * Explain lookups with a downloaded open model where Gemini Nano isn't available (#43, beta).
     * Off until the owner settles the default model from the device benchmark.
     */
    val onDeviceLlm: Boolean = false,
    /** The general on-device model the user chose (`LlmModel.id`), or empty for the device's advice. */
    val onDeviceLlmModel: String = "",
    /** Model offers the user declined on the lookup card: "*" for the first one, or language codes. */
    val declinedLlmOffers: Set<String> = emptySet(),
    /** Debug: center speaker embeddings on the episode's mean in the final speaker pass (#41). */
    val debugCenterSpeakers: Boolean = false,
    /** Transcribe the next downloaded Up Next episodes while the app is open and idle. */
    val transcribeAhead: Boolean = true,
    /** Language lookups are shown in (BCP-47 code, see `LookupLanguage`). */
    val lookupLanguage: String = "en",
    /**
     * Debug experiment (#73): Gemini Nano's answer path (an `AnswerPath` name), or empty for its
     * default, which depends on the lookup language (`AnswerPath.forGemini`).
     */
    val debugGeminiPath: String = "",
    /**
     * Debug experiment: the answer path every downloadable model uses (an `AnswerPath` name), or
     * empty for each model's own from the catalogue.
     */
    val debugAnswerPath: String = "",
    /** Debug: which models pick the dictionary sense in context (#85), a `SensePickSetting` name or empty for its default. */
    val debugSensePick: String = "",
    /** Debug test (#89): how "Ask Gemini (test)" opens the Gemini app (a `GeminiStyle` name), or empty for Plain. */
    val debugGeminiStyle: String = "",
    /** Debug test (#89): what "Ask Gemini (test)" asks (a `QuestionStyle` name), or empty for Plain. */
    val debugGeminiQuestion: String = "",
    /** Debug test (#89): pause playback when asking Gemini. */
    val debugPauseForGemini: Boolean = false,
    /** Language the player translates transcripts into, or empty for none. */
    val transcriptTranslation: String = "",
    /** Label speakers in on-device transcripts (#36); needs a speaker model on the device. */
    val speakerLabels: Boolean = false,
    val speakerModel: ModelChoice = ModelChoice.Default,
    /**
     * The language being studied (BCP-47), e.g. the default language filter in podcast search.
     * English for now; #44 can let the user choose it.
     */
    val studyLanguage: String = "en",
    /** The Podcasts tab's filters (#55): a base language code and a category, empty for any. */
    val libraryLanguage: String = "",
    val libraryCategory: String = "",
    val libraryTranscripts: Boolean = false,
    /** The notification permission was asked for once (on the first download); never ask again. */
    val askedNotificationPermission: Boolean = false,
    /**
     * Show the debug entry points: the Debug screen, the player's debug log item and its live debug
     * panel. [io.github.igarashitm.shadowcast.debug.DebugLog] records either way, so turning this on
     * after a problem still shows what led to it. On while the app is in testing; the default flips
     * to false before the first release.
     */
    val debugMenu: Boolean = true,
    /** The Podcasts tab's order (a `PodcastOrder` name) and direction, app-wide and not synced. */
    val podcastOrder: String = "Title",
    val podcastAscending: Boolean = true,
    /** The country of Apple's category charts (#53, an ISO code), or empty to follow the study language. */
    val chartsRegion: String = "",
    /** Podcast directories Add podcast doesn't search (#71), by `Directory` name; all are searched by default. */
    val disabledDirectories: Set<String> = emptySet(),
    /** The sync file's document URI (#70, experimental), or empty while sync is off. */
    val syncFile: String = "",
) {
    /** Without the Debug menu, an engine only it lists isn't used either: Automatic is (#92). */
    fun consistent(): Settings = if (engine in Engine.options(debugMenu)) this else copy(engine = Engine.AUTOMATIC)

    /** The library filters as [ShowFilters]. */
    val libraryFilters: ShowFilters
        get() = ShowFilters(
            language = libraryLanguage.ifEmpty { null },
            category = libraryCategory.ifEmpty { null },
            hasTranscripts = libraryTranscripts,
        )

    fun withLibraryFilters(filters: ShowFilters) = copy(
        libraryLanguage = filters.language.orEmpty(),
        libraryCategory = filters.category.orEmpty(),
        libraryTranscripts = filters.hasTranscripts,
    )

    companion object {
        val REFRESH_HOURS = listOf(1, 3, 6, 12, 24)
        val STORAGE_LIMITS_GB = listOf(null, 1, 2, 5, 10, 20)
        val DELETE_PLAYED_DAYS = listOf(null, 1, 7)
    }
}

/** Stores [Settings] in SharedPreferences and publishes changes. */
class AppSettings(private val prefs: SharedPreferences) {
    constructor(context: Context) : this(context.getSharedPreferences("settings", Context.MODE_PRIVATE))

    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<Settings> = _settings.asStateFlow()
    val current: Settings get() = _settings.value

    fun update(change: (Settings) -> Settings) {
        val next = change(_settings.value).consistent()
        prefs.edit {
            putInt(KEY_REFRESH_HOURS, next.refreshHours)
            putBoolean(KEY_REFRESH_UNMETERED, next.refreshUnmeteredOnly)
            putBoolean(KEY_DOWNLOAD_UNMETERED, next.downloadUnmeteredOnly)
            putInt(KEY_STORAGE_LIMIT, next.storageLimitGb ?: 0)
            putInt(KEY_DELETE_PLAYED, next.deletePlayedAfterDays ?: 0)
            putBoolean(KEY_QUEUE_DOWNLOADS, next.queueNewDownloads)
            putBoolean(KEY_CONTINUE_QUEUE, next.continueWithQueue)
            putBoolean(KEY_USE_GEMINI_NANO, next.useGeminiNano)
            putString(KEY_ENGINE, next.engine.key)
            putBoolean(KEY_SHADOWING, next.shadowing)
            putString(KEY_SHADOWING_GAP, next.shadowingGap.name)
            putString(KEY_NEW_PODCAST_QUEUE_MODE, next.newPodcastQueueMode.name)
            putBoolean(KEY_SHADOWING_TWICE, next.shadowingTwice)
            putBoolean(KEY_SHADOWING_TONE, next.shadowingTone)
            putString(KEY_PARAKEET_MODEL, next.parakeetModel)
            putBoolean(KEY_ASKED_PARAKEET, next.askedParakeetModel)
            putBoolean(KEY_DEBUG_SLOW_PARAKEET, next.debugSlowParakeet)
            putBoolean(KEY_DEBUG_CENTER_SPEAKERS, next.debugCenterSpeakers)
            putBoolean(KEY_DICTIONARY_AUTO_UPDATE, next.dictionaryAutoUpdate)
            putBoolean(KEY_OFFERED_DICTIONARY, next.offeredDictionary)
            putBoolean(KEY_ON_DEVICE_LLM, next.onDeviceLlm)
            putString(KEY_ON_DEVICE_LLM_MODEL, next.onDeviceLlmModel)
            putStringSet(KEY_DECLINED_LLM_OFFERS, next.declinedLlmOffers)
            putBoolean(KEY_TRANSCRIBE_AHEAD, next.transcribeAhead)
            putString(KEY_LOOKUP_LANGUAGE, next.lookupLanguage)
            putString(KEY_GEMINI_ANSWER_PATH, next.debugGeminiPath)
            remove(KEY_DEBUG_GEMINI_PATH)
            remove(KEY_LOOKUP_DIRECT)
            putString(KEY_DEBUG_ANSWER_PATH, next.debugAnswerPath)
            putString(KEY_SENSE_PICK, next.debugSensePick)
            remove(KEY_DEBUG_SENSE_PICK)
            putString(KEY_DEBUG_GEMINI_STYLE, next.debugGeminiStyle)
            putString(KEY_DEBUG_GEMINI_QUESTION, next.debugGeminiQuestion)
            putBoolean(KEY_DEBUG_PAUSE_FOR_GEMINI, next.debugPauseForGemini)
            putString(KEY_TRANSCRIPT_TRANSLATION, next.transcriptTranslation)
            putBoolean(KEY_SPEAKER_LABELS, next.speakerLabels)
            putString(KEY_SPEAKER_MODEL, next.speakerModel.name)
            putBoolean(KEY_ASKED_NOTIFICATIONS, next.askedNotificationPermission)
            putString(KEY_STUDY_LANGUAGE, next.studyLanguage)
            putString(KEY_LIBRARY_LANGUAGE, next.libraryLanguage)
            putString(KEY_LIBRARY_CATEGORY, next.libraryCategory)
            putBoolean(KEY_LIBRARY_TRANSCRIPTS, next.libraryTranscripts)
            putBoolean(KEY_DEBUG_MENU, next.debugMenu)
            putString(KEY_SYNC_FILE, next.syncFile)
            putStringSet(KEY_DISABLED_DIRECTORIES, next.disabledDirectories)
            putStringSet(KEY_DECLINED_DICTIONARIES, next.declinedDictionaries)
            putString(KEY_PODCAST_ORDER, next.podcastOrder)
            putString(KEY_CHARTS_REGION, next.chartsRegion)
            putBoolean(KEY_PODCAST_ASCENDING, next.podcastAscending)
        }
        _settings.value = next
    }

    private fun read(): Settings {
        val defaults = Settings()
        return Settings(
            refreshHours = prefs.getInt(KEY_REFRESH_HOURS, defaults.refreshHours),
            refreshUnmeteredOnly = prefs.getBoolean(KEY_REFRESH_UNMETERED, defaults.refreshUnmeteredOnly),
            downloadUnmeteredOnly = prefs.getBoolean(KEY_DOWNLOAD_UNMETERED, defaults.downloadUnmeteredOnly),
            storageLimitGb = prefs.getInt(KEY_STORAGE_LIMIT, 0).takeIf { it > 0 },
            deletePlayedAfterDays = prefs.getInt(KEY_DELETE_PLAYED, 0).takeIf { it > 0 },
            queueNewDownloads = prefs.getBoolean(KEY_QUEUE_DOWNLOADS, defaults.queueNewDownloads),
            continueWithQueue = prefs.getBoolean(KEY_CONTINUE_QUEUE, defaults.continueWithQueue),
            useGeminiNano = prefs.getBoolean(KEY_USE_GEMINI_NANO, defaults.useGeminiNano),
            shadowing = prefs.getBoolean(KEY_SHADOWING, defaults.shadowing),
            shadowingGap = Shadowing.Gap.entries.firstOrNull { it.name == prefs.getString(KEY_SHADOWING_GAP, null) }
                ?: defaults.shadowingGap,
            newPodcastQueueMode = QueueMode.entries.firstOrNull {
                it.name == prefs.getString(KEY_NEW_PODCAST_QUEUE_MODE, null)
            } ?: defaults.newPodcastQueueMode,
            shadowingTwice = prefs.getBoolean(KEY_SHADOWING_TWICE, defaults.shadowingTwice),
            shadowingTone = prefs.getBoolean(KEY_SHADOWING_TONE, defaults.shadowingTone),
            engine = Engine.of(prefs.getString(KEY_ENGINE, null))
                ?: migratedEngine(prefs.getBoolean(KEY_USE_GEMINI_NANO, defaults.useGeminiNano)),
            parakeetModel = prefs.getString(KEY_PARAKEET_MODEL, null) ?: defaults.parakeetModel,
            askedParakeetModel = prefs.getBoolean(KEY_ASKED_PARAKEET, defaults.askedParakeetModel),
            debugSlowParakeet = prefs.getBoolean(KEY_DEBUG_SLOW_PARAKEET, defaults.debugSlowParakeet),
            debugCenterSpeakers = prefs.getBoolean(KEY_DEBUG_CENTER_SPEAKERS, defaults.debugCenterSpeakers),
            dictionaryAutoUpdate = prefs.getBoolean(KEY_DICTIONARY_AUTO_UPDATE, defaults.dictionaryAutoUpdate),
            offeredDictionary = prefs.getBoolean(KEY_OFFERED_DICTIONARY, defaults.offeredDictionary),
            onDeviceLlm = prefs.getBoolean(KEY_ON_DEVICE_LLM, defaults.onDeviceLlm),
            onDeviceLlmModel = prefs.getString(KEY_ON_DEVICE_LLM_MODEL, null) ?: defaults.onDeviceLlmModel,
            declinedLlmOffers = prefs.getStringSet(
                KEY_DECLINED_LLM_OFFERS,
                null,
            )?.toSet() ?: defaults.declinedLlmOffers,
            transcribeAhead = prefs.getBoolean(KEY_TRANSCRIBE_AHEAD, defaults.transcribeAhead),
            lookupLanguage = prefs.getString(KEY_LOOKUP_LANGUAGE, null) ?: defaults.lookupLanguage,
            debugGeminiPath = prefs.getString(KEY_GEMINI_ANSWER_PATH, null) ?: migratedGeminiPath(),
            debugAnswerPath = prefs.getString(KEY_DEBUG_ANSWER_PATH, null) ?: defaults.debugAnswerPath,
            debugSensePick = prefs.getString(KEY_SENSE_PICK, null) ?: defaults.debugSensePick,
            debugGeminiStyle = prefs.getString(KEY_DEBUG_GEMINI_STYLE, null) ?: defaults.debugGeminiStyle,
            debugGeminiQuestion = prefs.getString(KEY_DEBUG_GEMINI_QUESTION, null) ?: defaults.debugGeminiQuestion,
            debugPauseForGemini = prefs.getBoolean(KEY_DEBUG_PAUSE_FOR_GEMINI, defaults.debugPauseForGemini),
            transcriptTranslation = prefs.getString(KEY_TRANSCRIPT_TRANSLATION, null) ?: defaults.transcriptTranslation,
            speakerLabels = prefs.getBoolean(KEY_SPEAKER_LABELS, defaults.speakerLabels),
            speakerModel = prefs.getString(KEY_SPEAKER_MODEL, null)
                ?.let { name -> ModelChoice.entries.firstOrNull { it.name == name } } ?: defaults.speakerModel,
            askedNotificationPermission = prefs.getBoolean(
                KEY_ASKED_NOTIFICATIONS,
                defaults.askedNotificationPermission,
            ),
            studyLanguage = prefs.getString(KEY_STUDY_LANGUAGE, null) ?: defaults.studyLanguage,
            libraryLanguage = prefs.getString(KEY_LIBRARY_LANGUAGE, null) ?: defaults.libraryLanguage,
            libraryCategory = prefs.getString(KEY_LIBRARY_CATEGORY, null) ?: defaults.libraryCategory,
            libraryTranscripts = prefs.getBoolean(KEY_LIBRARY_TRANSCRIPTS, defaults.libraryTranscripts),
            debugMenu = prefs.getBoolean(KEY_DEBUG_MENU, defaults.debugMenu),
            syncFile = prefs.getString(KEY_SYNC_FILE, null) ?: defaults.syncFile,
            disabledDirectories = prefs.getStringSet(KEY_DISABLED_DIRECTORIES, null)?.toSet()
                ?: defaults.disabledDirectories,
            declinedDictionaries = prefs.getStringSet(KEY_DECLINED_DICTIONARIES, null)?.toSet()
                ?: defaults.declinedDictionaries,
            podcastOrder = prefs.getString(KEY_PODCAST_ORDER, null) ?: defaults.podcastOrder,
            chartsRegion = prefs.getString(KEY_CHARTS_REGION, null) ?: defaults.chartsRegion,
            podcastAscending = prefs.getBoolean(KEY_PODCAST_ASCENDING, defaults.podcastAscending),
        ).consistent()
    }

    /**
     * Gemini Nano's answer path from the settings [KEY_GEMINI_ANSWER_PATH] replaced. The first had no
     * "Default" to go back to, so its English + ML Kit may only mean the default of the time: it
     * becomes the default once. The other paths were chosen, and stay.
     */
    private fun migratedGeminiPath(): String {
        val old = prefs.getString(KEY_DEBUG_GEMINI_PATH, null)
            ?: if (prefs.getBoolean(KEY_LOOKUP_DIRECT, false)) "DIRECT" else ""
        return if (old == "ENGLISH_ML_KIT") "" else old
    }

    private companion object {
        const val KEY_REFRESH_HOURS = "refreshHours"
        const val KEY_REFRESH_UNMETERED = "refreshUnmeteredOnly"
        const val KEY_DOWNLOAD_UNMETERED = "downloadUnmeteredOnly"
        const val KEY_STORAGE_LIMIT = "storageLimitGb"
        const val KEY_DELETE_PLAYED = "deletePlayedAfterDays"
        const val KEY_QUEUE_DOWNLOADS = "queueNewDownloads"
        const val KEY_CONTINUE_QUEUE = "continueWithQueue"
        const val KEY_USE_GEMINI_NANO = "useGeminiNano"
        const val KEY_ENGINE = "engine"
        const val KEY_SHADOWING = "shadowing"
        const val KEY_SHADOWING_GAP = "shadowingGap"
        const val KEY_NEW_PODCAST_QUEUE_MODE = "newPodcastQueueMode"
        const val KEY_SHADOWING_TWICE = "shadowingTwice"
        const val KEY_SHADOWING_TONE = "shadowingTone"
        const val KEY_PARAKEET_MODEL = "parakeetModel"
        const val KEY_ASKED_PARAKEET = "askedParakeetModel"
        const val KEY_DEBUG_SLOW_PARAKEET = "debugSlowParakeet"
        const val KEY_DEBUG_CENTER_SPEAKERS = "debugCenterSpeakers"
        const val KEY_DICTIONARY_AUTO_UPDATE = "dictionaryAutoUpdate"
        const val KEY_OFFERED_DICTIONARY = "offeredDictionary"
        const val KEY_ON_DEVICE_LLM = "onDeviceLlm"
        const val KEY_ON_DEVICE_LLM_MODEL = "onDeviceLlmModel"
        const val KEY_DECLINED_LLM_OFFERS = "declinedLlmOffers"
        const val KEY_TRANSCRIBE_AHEAD = "transcribeAhead"
        const val KEY_LOOKUP_LANGUAGE = "lookupLanguage"

        /** The "answer directly" switch [KEY_DEBUG_GEMINI_PATH] replaced. */
        const val KEY_LOOKUP_DIRECT = "lookupAnswerDirectly"

        /** Gemini Nano's answer path without a "Default" choice, which [KEY_GEMINI_ANSWER_PATH] replaced. */
        const val KEY_DEBUG_GEMINI_PATH = "debugGeminiPath"
        const val KEY_GEMINI_ANSWER_PATH = "geminiAnswerPath"
        const val KEY_DEBUG_ANSWER_PATH = "debugAnswerPath"

        /** The on/off switch [KEY_SENSE_PICK] replaced. Not read: it was saved as on without being chosen. */
        const val KEY_DEBUG_SENSE_PICK = "debugSensePick"
        const val KEY_SENSE_PICK = "sensePick"
        const val KEY_DEBUG_GEMINI_STYLE = "debugGeminiStyle"
        const val KEY_DEBUG_GEMINI_QUESTION = "debugGeminiQuestion"
        const val KEY_DEBUG_PAUSE_FOR_GEMINI = "debugPauseForGemini"
        const val KEY_TRANSCRIPT_TRANSLATION = "transcriptTranslation"
        const val KEY_SPEAKER_LABELS = "speakerLabels"
        const val KEY_SPEAKER_MODEL = "speakerModel"
        const val KEY_ASKED_NOTIFICATIONS = "askedNotificationPermission"
        const val KEY_STUDY_LANGUAGE = "studyLanguage"
        const val KEY_LIBRARY_LANGUAGE = "libraryLanguage"
        const val KEY_LIBRARY_CATEGORY = "libraryCategory"
        const val KEY_LIBRARY_TRANSCRIPTS = "libraryTranscripts"
        const val KEY_DEBUG_MENU = "debugMenu"
        const val KEY_SYNC_FILE = "syncFile"
        const val KEY_DISABLED_DIRECTORIES = "disabledDirectories"
        const val KEY_DECLINED_DICTIONARIES = "declinedDictionaries"
        const val KEY_PODCAST_ORDER = "podcastOrder"
        const val KEY_CHARTS_REGION = "chartsRegion"
        const val KEY_PODCAST_ASCENDING = "podcastAscending"
    }
}
