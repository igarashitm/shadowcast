package io.github.igarashitm.shadowcast

import android.app.ActivityManager
import android.app.Application
import android.os.storage.StorageManager
import android.security.NetworkSecurityPolicy
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import io.github.igarashitm.shadowcast.ai.LlmModelStore
import io.github.igarashitm.shadowcast.ai.LlmRuntimes
import io.github.igarashitm.shadowcast.ai.ModelGate
import io.github.igarashitm.shadowcast.ai.OnDeviceLookupModel
import io.github.igarashitm.shadowcast.asr.AsrModelStore
import io.github.igarashitm.shadowcast.asr.ParakeetSetup
import io.github.igarashitm.shadowcast.data.EpisodeStore
import io.github.igarashitm.shadowcast.data.LibrarySync
import io.github.igarashitm.shadowcast.data.PodcastRepository
import io.github.igarashitm.shadowcast.data.RefreshWorker
import io.github.igarashitm.shadowcast.data.RetranscribeStore
import io.github.igarashitm.shadowcast.data.db.ShadowcastDatabase
import io.github.igarashitm.shadowcast.debug.DebugLog
import io.github.igarashitm.shadowcast.dictionary.DictionaryStore
import io.github.igarashitm.shadowcast.dictionary.DictionaryUpdateWorker
import io.github.igarashitm.shadowcast.download.ActiveDownloads
import io.github.igarashitm.shadowcast.download.AudioDownloader
import io.github.igarashitm.shadowcast.download.EpisodeDownloads
import io.github.igarashitm.shadowcast.feed.AppleCharts
import io.github.igarashitm.shadowcast.feed.Chapters
import io.github.igarashitm.shadowcast.feed.FeedFetcher
import io.github.igarashitm.shadowcast.feed.FyydSearch
import io.github.igarashitm.shadowcast.feed.LanguageIdentifier
import io.github.igarashitm.shadowcast.feed.MlKitLanguageIdentifier
import io.github.igarashitm.shadowcast.feed.PodcastDirectory
import io.github.igarashitm.shadowcast.feed.PodcastSearch
import io.github.igarashitm.shadowcast.lookup.MlKitTranslator
import io.github.igarashitm.shadowcast.lookup.Translator
import io.github.igarashitm.shadowcast.net.Cleartext
import io.github.igarashitm.shadowcast.net.Http
import io.github.igarashitm.shadowcast.playback.NowPlaying
import io.github.igarashitm.shadowcast.settings.AppSettings
import io.github.igarashitm.shadowcast.speaker.SherpaSpeakerEmbedder
import io.github.igarashitm.shadowcast.speaker.SpeakerModelStore
import io.github.igarashitm.shadowcast.sync.DeviceSync
import io.github.igarashitm.shadowcast.sync.SyncWorker
import io.github.igarashitm.shadowcast.transcript.PublisherTranscripts
import io.github.igarashitm.shadowcast.transcript.TranscriptionPause
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * App-wide singletons shared by the view models: one database, one HTTP client. Plain manual
 * wiring; the app is small enough not to need a dependency injection framework.
 */
class AppContainer(app: Application) {
    /** For work that must finish even if the screen or service that started it goes away (e.g. saving). */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val nowPlaying = NowPlaying()
    val database: ShadowcastDatabase by lazy { ShadowcastDatabase.create(app) }
    val episodes: EpisodeStore by lazy { EpisodeStore(app, database) }
    val http: OkHttpClient by lazy { Http.client() }
    val downloads: EpisodeDownloads by lazy { EpisodeDownloads(app, database) }
    val activeDownloads = ActiveDownloads()

    /** One on-device model at a time, for everything that uses it (transcription, lookups, benchmarks). */
    val modelGate = ModelGate()

    /** Held by benchmarks, so no episode is transcribed meanwhile. */
    val transcriptionPause = TranscriptionPause()
    val downloader: AudioDownloader by lazy {
        val storage = app.getSystemService(StorageManager::class.java)
        AudioDownloader(http) { folder ->
            runCatching { storage.getAllocatableBytes(storage.getUuidForPath(folder)) }.getOrDefault(Long.MAX_VALUE)
        }
    }
    val podcasts: PodcastRepository by lazy {
        PodcastRepository(
            database,
            FeedFetcher(http),
            episodes,
            downloads,
            newQueueMode = { settings.current.newPodcastQueueMode },
        )
    }
    val settings: AppSettings by lazy { AppSettings(app) }
    val retranscribe: RetranscribeStore by lazy { RetranscribeStore(app) }
    val publisherTranscripts: PublisherTranscripts by lazy { PublisherTranscripts(http) }
    val chapters: Chapters by lazy { Chapters(http) }

    /** Apple's category charts, for browsing a category with nothing typed (#53). */
    val charts: AppleCharts by lazy { AppleCharts(http) }

    /** The directories Add podcast searches (#71), each one the user can turn off in Settings. */
    val directories: List<PodcastDirectory> by lazy { listOf(PodcastSearch(http), FyydSearch(http)) }
    val languageIdentifier: LanguageIdentifier by lazy { MlKitLanguageIdentifier() }
    val speakerModels: SpeakerModelStore by lazy {
        SpeakerModelStore(File(app.filesDir, "models/speaker"), downloader, SherpaSpeakerEmbedder::validate)
    }
    val translator: Translator by lazy { MlKitTranslator() }
    val asrModels: AsrModelStore by lazy { AsrModelStore(File(app.filesDir, "models/asr"), downloader) }
    val parakeet: ParakeetSetup by lazy { ParakeetSetup(app, asrModels, settings, appScope) }
    val llmModels: LlmModelStore by lazy { LlmModelStore(File(app.filesDir, "models/llm"), downloader) }

    /** Lookups without Gemini Nano, with a downloaded open model (#43). */
    val onDeviceLookup: OnDeviceLookupModel by lazy {
        val memory = app.getSystemService(ActivityManager::class.java)
        OnDeviceLookupModel(
            llmModels,
            LlmRuntimes.create(),
            LlmRuntimes.japanese(),
            parakeet.engine,
            app.cacheDir,
            appScope,
            memory = {
                val now = ActivityManager.MemoryInfo().also(memory::getMemoryInfo)
                OnDeviceLookupModel.Memory(now.availMem, now.lowMemory)
            },
        )
    }
    val dictionaries: DictionaryStore by lazy {
        DictionaryStore(File(app.filesDir, "dictionaries"), downloader) { url -> smallDownload(url) }
    }

    /** A small file (release information, a manifest) over HTTPS, for [dictionaries]' update check. */
    private suspend fun smallDownload(url: String): ByteArray = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url).header("Accept", "application/vnd.github+json, */*").build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("$url answered ${response.code}")
            val body = response.body
            if (body.contentLength() > SMALL_DOWNLOAD_BYTES) throw IOException("$url is unexpectedly large")
            body.source().apply { request(SMALL_DOWNLOAD_BYTES + 1) }.let { source ->
                if (source.buffer.size > SMALL_DOWNLOAD_BYTES) throw IOException("$url is unexpectedly large")
                source.readByteArray()
            }
        }
    }
    private companion object {
        const val SMALL_DOWNLOAD_BYTES = 1_000_000L
    }

    val sync: LibrarySync by lazy { LibrarySync(database, podcasts, downloads, settings) }

    /** Sync between devices through a shared file (#70, experimental); idle while none is chosen. */
    val deviceSync: DeviceSync by lazy { DeviceSync(app, database, podcasts, episodes, settings, nowPlaying, appScope) }
}

class ShadowcastApplication :
    Application(),
    SingletonImageLoader.Factory {
    val container: AppContainer by lazy { AppContainer(this) }

    /** Artwork loads through the shared HTTP client (User-Agent, https-only redirects) with Coil's disk cache. */
    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
        .components { add(OkHttpNetworkFetcherFactory(callFactory = { container.http })) }
        .crossfade(true)
        .build()

    override fun onCreate() {
        super.onCreate()
        DebugLog.init(this)
        Cleartext.permitted = NetworkSecurityPolicy.getInstance()::isCleartextTrafficPermitted
        val settings = container.settings.current
        RefreshWorker.schedule(this, settings)
        RefreshWorker.refreshIfStale(this, settings)
        container.parakeet
        container.appScope.launch(Dispatchers.IO) {
            container.asrModels.deleteRemoved()
            container.llmModels.deleteRemoved()
            val benchmarks = File(filesDir, "models/translation")
            container.llmModels.adoptCat(File(benchmarks, "cat-translate-0.8b-q4_k_m"))
            // The benchmark's LiteRT-LM files of it, up to 850 MB that nothing shows or uses any more.
            for (old in listOf("int4", "int8")) File(benchmarks, "cat-translate-0.8b-$old").deleteRecursively()
        }
        DictionaryUpdateWorker.schedule(this, settings.dictionaryAutoUpdate)
        SyncWorker.schedule(this, enabled = settings.syncFile.isNotEmpty())
    }

    /**
     * Leaving the app's screens frees the Parakeet model's memory when nothing is transcribing, and the
     * lookup model's; the latter goes as soon as memory runs short too, which Android 12 and 13 report.
     */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_UI_HIDDEN) {
            container.parakeet.engine.onBackground()
            container.onDeviceLookup.onBackground()
        } else if (level >= RUNNING_LOW) {
            container.onDeviceLookup.onLowMemory()
        }
    }

    private companion object {
        /** `TRIM_MEMORY_RUNNING_LOW`, deprecated because Android 14 stopped sending it. */
        const val RUNNING_LOW = 10
    }
}

val Application.container: AppContainer get() = (this as ShadowcastApplication).container
