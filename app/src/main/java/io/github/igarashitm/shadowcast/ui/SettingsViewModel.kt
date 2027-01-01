package io.github.igarashitm.shadowcast.ui

import android.app.ActivityManager
import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.igarashitm.shadowcast.ai.LlmChoice
import io.github.igarashitm.shadowcast.ai.LlmModel
import io.github.igarashitm.shadowcast.asr.AsrModel
import io.github.igarashitm.shadowcast.asr.ModelAdvisor
import io.github.igarashitm.shadowcast.container
import io.github.igarashitm.shadowcast.data.QueueMode
import io.github.igarashitm.shadowcast.data.RefreshWorker
import io.github.igarashitm.shadowcast.data.Retranscribe
import io.github.igarashitm.shadowcast.data.retranscribeCandidate
import io.github.igarashitm.shadowcast.debug.DebugLog
import io.github.igarashitm.shadowcast.dictionary.DictionaryPackInfo
import io.github.igarashitm.shadowcast.dictionary.DictionaryStore
import io.github.igarashitm.shadowcast.dictionary.DictionaryUpdateWorker
import io.github.igarashitm.shadowcast.feed.Directory
import io.github.igarashitm.shadowcast.language.Languages
import io.github.igarashitm.shadowcast.lookup.DictionaryOffer
import io.github.igarashitm.shadowcast.settings.Settings
import io.github.igarashitm.shadowcast.speaker.ModelChoice
import io.github.igarashitm.shadowcast.speaker.ModelState
import io.github.igarashitm.shadowcast.sync.SyncStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** App settings; changes that affect background refresh reschedule it. */
class SettingsViewModel(private val app: Application) : AndroidViewModel(app) {
    private val store = app.container.settings
    val settings: StateFlow<Settings> = store.settings

    private val speakerModels = app.container.speakerModels

    private val deviceSync = app.container.deviceSync

    /** The podcast directories this build can search (#71), for their toggles. */
    val directories: List<Directory> = app.container.directories.map { it.directory }

    /** Sync between devices (#70): the file and how the last sync went. */
    val syncStatus: StateFlow<SyncStatus> = deviceSync.status

    fun useSyncFile(uri: Uri) = deviceSync.useFile(uri.toString())

    fun syncNow() {
        app.container.appScope.launch { deviceSync.syncNow("Sync now") }
    }

    fun stopSync() = deviceSync.stop()

    /** Gives every followed podcast [mode] for new downloads (#78), when the user says so. */
    fun applyQueueModeToAll(mode: QueueMode) {
        app.container.appScope.launch { app.container.podcasts.setQueueModeForAll(mode) }
    }

    private val transcribed = app.container.episodes.observeTranscribed()
        .map { list -> list.map { it.retranscribeCandidate() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Engines that made the on-device transcripts of downloaded episodes, with how many each. */
    val transcriptEngines: StateFlow<List<Pair<String?, Int>>> = transcribed
        .map(Retranscribe::engines)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Queues every eligible episode made with [engine] to be transcribed again. */
    fun retranscribeMadeWith(engine: String?) {
        val ids = Retranscribe.madeWith(transcribed.value, engine)
        app.container.retranscribe.update { it.add(ids) }
        DebugLog.i("Transcription", "Queued ${ids.size} episodes made with ${engine ?: "an unrecorded engine"}")
    }

    fun cancelRetranscription() {
        app.container.retranscribe.update { it.cancel() }
        DebugLog.i("Transcription", "Cancelled the re-transcription queue")
    }
    private val parakeet = app.container.parakeet

    /** Each speech recognition model's download state, by id. */
    val asrModels: StateFlow<Map<String, ModelState>> = app.container.asrModels.states

    /** What speaks against the larger Parakeet model on this device, worked out when Settings opens. */
    val parakeetCaution: ModelAdvisor.Caution? by lazy { parakeet.highAccuracyCaution() }

    fun chooseParakeetModel(model: AsrModel) = parakeet.choose(model)

    fun downloadParakeetModel(model: AsrModel) = parakeet.download(model)

    fun deleteParakeetModel(model: AsrModel) = parakeet.delete(model)

    private val llmModels = app.container.llmModels

    /** Each on-device lookup model's download state, by id (#43). */
    val llmStates: StateFlow<Map<String, ModelState>> = llmModels.states

    /** The general lookup model this device should use (#43), by memory. */
    val llmAdvice: LlmChoice.Advice by lazy {
        val info = ActivityManager.MemoryInfo()
        app.getSystemService(ActivityManager::class.java).getMemoryInfo(info)
        LlmChoice.advise(info.totalMem)
    }

    /** Whether this device can run the model that explains English in Japanese (#93). */
    val canExplainInJapanese: Boolean get() = app.container.onDeviceLookup.canExplainInJapanese

    fun chooseLlm(model: LlmModel) = update { it.copy(onDeviceLlmModel = model.id) }

    fun downloadLlm(model: LlmModel) {
        app.container.appScope.launch {
            try {
                llmModels.download(model)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DebugLog.w("Settings", "Couldn't download ${model.name}", e)
            }
        }
    }

    fun deleteLlm(model: LlmModel) = llmModels.delete(model)

    private val dictionaries = app.container.dictionaries

    /** Each dictionary pack's state, by id (#50). */
    val dictionaryStates: StateFlow<Map<String, ModelState>> = dictionaries.states

    fun downloadDictionary(id: String) {
        app.container.appScope.launch { dictionaries.download(id) }
    }

    fun deleteDictionary(id: String) = dictionaries.delete(id)

    private val _contentLanguages = MutableStateFlow<Set<String>>(emptySet())

    /**
     * The languages the library is in: subscriptions and opened files ([Languages.resolve], as
     * transcription does). Settings says which dictionary packs they use (PackUses).
     */
    val contentLanguages: StateFlow<Set<String>> = _contentLanguages.asStateFlow()

    private suspend fun refreshContentLanguages(): Set<String> {
        val study = store.current.studyLanguage
        val languages = withContext(Dispatchers.IO) {
            val database = app.container.database
            database.podcasts().listAll().map { Languages.resolve(it.languageOverride, null, it.language, study) } +
                database.episodes().listOpened().filter { it.podcastId == null }
                    .map { Languages.resolve(null, it.languageOverride, null, study) }
        }.toSet()
        _contentLanguages.value = languages
        return languages
    }

    /** Reads the library's languages again, as Settings opens. */
    fun refreshLanguages() {
        viewModelScope.launch { refreshContentLanguages() }
    }

    private val _packOffers = MutableStateFlow<List<DictionaryPackInfo>>(emptyList())

    /** Bilingual packs to ask about after choosing a lookup language here (#82), one dialog each in turn. */
    val packOffers: StateFlow<List<DictionaryPackInfo>> = _packOffers.asStateFlow()

    /**
     * Sets the lookup language and asks about each missing bilingual pack into it for the languages
     * the library is in ([contentLanguages]).
     */
    fun chooseLookupLanguage(code: String) {
        update { it.copy(lookupLanguage = code) }
        viewModelScope.launch {
            val languages = refreshContentLanguages()
            _packOffers.value = DictionaryOffer.packsForChoice(
                code,
                languages,
                dictionaries.installed(),
                store.current.declinedDictionaries,
            )
        }
    }

    fun acceptPackOffer() {
        val pack = _packOffers.value.firstOrNull() ?: return
        _packOffers.value = _packOffers.value.drop(1)
        downloadDictionary(pack.id)
    }

    /** "Not now": remembered for the pack, so no lookup-language choice asks again. */
    fun declinePackOffer() {
        val pack = _packOffers.value.firstOrNull() ?: return
        update { it.copy(declinedDictionaries = it.declinedDictionaries + pack.id) }
        _packOffers.value = _packOffers.value.drop(1)
    }

    /** Which release each installed pack came from, and when. */
    val dictionaryReleases: StateFlow<Map<String, DictionaryStore.InstalledPack>> = dictionaries.installedInfo

    fun checkDictionaryUpdates() = DictionaryUpdateWorker.checkNow(app)

    /** Installs a dictionary pack from a file the user picked, for testing before packs are published. */
    fun loadDictionary(uri: Uri) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { app.contentResolver.openInputStream(uri)?.use { dictionaries.load(it) } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DebugLog.w("Dictionary", "Couldn't load a dictionary pack from the file", e)
            }
        }
    }

    val defaultSpeakerModel: StateFlow<ModelState> = speakerModels.default
    val customSpeakerModel: StateFlow<ModelState> = speakerModels.custom

    /** Downloads the default speaker model; turning speaker labels on starts it too. */
    fun downloadSpeakerModel() {
        app.container.appScope.launch { speakerModels.downloadDefault() }
    }

    /** Uses a speaker model file the user downloaded themselves. */
    fun importSpeakerModel(uri: Uri) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { app.contentResolver.openInputStream(uri)?.use { speakerModels.import(it) } }
            if (speakerModels.custom.value is ModelState.Ready) update { it.copy(speakerModel = ModelChoice.Custom) }
        }
    }

    fun removeCustomSpeakerModel() {
        speakerModels.deleteCustom()
        update { it.copy(speakerModel = ModelChoice.Default) }
    }

    fun update(change: (Settings) -> Settings) {
        val before = store.current
        store.update(change)
        val after = store.current
        if (before.dictionaryAutoUpdate != after.dictionaryAutoUpdate) {
            DictionaryUpdateWorker.schedule(app, after.dictionaryAutoUpdate)
        }
        if (before.refreshHours != after.refreshHours || before.refreshUnmeteredOnly != after.refreshUnmeteredOnly) {
            RefreshWorker.schedule(app, after)
        }
        if (after.speakerLabels && after.speakerModel == ModelChoice.Default &&
            speakerModels.default.value !is ModelState.Ready
        ) {
            downloadSpeakerModel()
        }
    }
}
