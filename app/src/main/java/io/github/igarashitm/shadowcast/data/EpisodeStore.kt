package io.github.igarashitm.shadowcast.data

import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.net.toUri
import androidx.room.withTransaction
import io.github.igarashitm.shadowcast.R
import io.github.igarashitm.shadowcast.audio.AudioDecoder
import io.github.igarashitm.shadowcast.data.db.EpisodeEntity
import io.github.igarashitm.shadowcast.data.db.ShadowcastDatabase
import io.github.igarashitm.shadowcast.debug.DebugLog
import io.github.igarashitm.shadowcast.feed.FeedPerson
import io.github.igarashitm.shadowcast.speaker.EpisodeSpeakers
import io.github.igarashitm.shadowcast.speaker.IntroNames
import io.github.igarashitm.shadowcast.speaker.PhraseVoice
import io.github.igarashitm.shadowcast.speaker.PodcastVoices
import io.github.igarashitm.shadowcast.speaker.SpeakerReport
import io.github.igarashitm.shadowcast.transcript.PublisherTranscript
import io.github.igarashitm.shadowcast.transcript.TextTranscript
import io.github.igarashitm.shadowcast.transcript.TranscriptParagraph
import io.github.igarashitm.shadowcast.transcript.TranscriptSegment
import io.github.igarashitm.shadowcast.transcript.TranscriptSource
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Episode metadata lives in the Room database; transcripts live in app-private files,
 * `library/transcripts/<id>.jsonl`, one line per transcribed phrase (see [TranscriptCodec]).
 *
 * On first use, opened files from the older `library/episodes.json` index are imported.
 */
class EpisodeStore(private val context: Context, private val db: ShadowcastDatabase) {
    private val root = File(context.filesDir, "library").apply { mkdirs() }
    private val legacyIndex = File(root, "episodes.json")
    private val transcriptDir = File(root, "transcripts").apply { mkdirs() }
    private val artworkDir = File(root, "artwork").apply { mkdirs() }
    private val translationDir = File(root, "translations").apply { mkdirs() }
    private val speakerDir = File(root, "speakers").apply { mkdirs() }
    private val textTranscriptDir = File(root, "text-transcripts").apply { mkdirs() }
    private val podcastVoiceDir = File(root, "voices").apply { mkdirs() }
    private val dao = db.episodes()
    private val lock = Mutex()
    private var imported = false
    private var separated = false

    /** Episodes the user has opened, most recent first. */
    suspend fun list(): List<Episode> = withLock { dao.listOpened().map { it.toEpisode() } }

    /** The episode opened most recently, for resuming playback after a reboot (#67). */
    suspend fun lastOpened(): Episode? = withLock { dao.lastOpened()?.toEpisode() }

    /** [lastOpened] as it changes, for the mini player's pick when nothing is loaded. */
    fun observeLastOpened(): Flow<Episode?> = dao.observeLastOpened().map { it?.toEpisode() }

    suspend fun get(id: String): Episode? = withLock { dao.get(id)?.toEpisode() }

    /** [id] as it changes (its transcription progress, sync, chosen source), for the playback service (#66). */
    fun observe(id: String): Flow<Episode?> = dao.observe(id).map { it?.toEpisode() }

    /** Episodes whose audio is on the device: downloads and opened files. */
    suspend fun listOnDevice(): List<Episode> = withLock {
        (dao.listOpened() + dao.listPodcastEpisodes()).filter { it.localUri != null }.distinctBy { it.id }
            .map { it.toEpisode() }
    }

    /** Episodes with a transcript (or part of one), most recently opened first. */
    fun observeTranscribed(): Flow<List<Episode>> = dao.observeTranscribed().map { list -> list.map { it.toEpisode() } }

    /** Returns the stored episode for a local file, creating it if it hasn't been opened before. */
    suspend fun openOrCreate(uri: Uri): Episode = withLock {
        val id = idFor(uri)
        val now = System.currentTimeMillis()
        val entity = dao.get(id)?.copy(lastOpenedAt = now)
            ?: EpisodeEntity(
                id = id,
                title = displayName(uri),
                localUri = uri.toString(),
                durationMs = AudioDecoder.durationMs(context, uri),
                lastOpenedAt = now,
                addedAt = now,
                artworkUrl = embeddedArtwork(id, uri),
            )
        dao.upsert(entity)
        entity.toEpisode()
    }

    /** Marks a stored episode (e.g. a downloaded podcast episode) as opened now. */
    suspend fun markOpened(id: String): Episode? = withLock {
        val entity = dao.get(id)?.copy(lastOpenedAt = System.currentTimeMillis()) ?: return@withLock null
        dao.upsert(entity)
        entity.toEpisode()
    }

    suspend fun update(id: String, change: (Episode) -> Episode) = withLock {
        db.withTransaction {
            val entity = dao.get(id) ?: return@withTransaction
            dao.upsert(entity.withChanges(change(entity.toEpisode())))
        }
    }

    /**
     * Removes an episode from the library. A local file is forgotten entirely (the file itself is
     * not deleted); a podcast episode stays in its podcast but loses position and transcript.
     */
    suspend fun delete(id: String) = withLock {
        val entity = dao.get(id) ?: return@withLock
        if (entity.podcastId == null) {
            entity.localUri?.let { uri ->
                runCatching {
                    context.contentResolver.releasePersistableUriPermission(
                        uri.toUri(),
                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                }
            }
            dao.delete(id)
        } else {
            dao.upsert(
                entity.copy(
                    positionMs = 0,
                    lastOpenedAt = null,
                    transcribedMs = 0,
                    transcriptComplete = false,
                    transcriptEngine = null,
                ),
            )
            DebugLog.i("Library", "Removed \"${entity.title}\" from Recent; played state kept")
        }
        deleteTranscript(id)
    }

    fun observeQueue(): Flow<List<Episode>> = dao.observeQueue().map { list -> list.map { it.toEpisode() } }

    suspend fun enqueue(id: String) = withLock { dao.enqueue(id) }

    suspend fun dequeue(id: String) = withLock { dao.dequeue(id) }

    /** Moves a queued episode to [toIndex] in Up Next. */
    suspend fun moveInQueue(id: String, toIndex: Int) = reorder { QueueOrder.move(it, id, toIndex) }

    /** Queues [id] to play right after [currentId] (or first). */
    suspend fun playNext(id: String, currentId: String?) = reorder { QueueOrder.playNext(it, id, currentId) }

    suspend fun playLast(id: String) = reorder { QueueOrder.playLast(it, id) }

    /** Adds a new download to Up Next as its podcast's [mode] says. */
    suspend fun addNewDownload(id: String, mode: QueueMode) = reorder { ids ->
        val published = (ids + id).associateWith { dao.publishedAt(it) }
        QueueOrder.add(ids, id, mode) { published[it] } ?: ids
    }

    /**
     * Playback of [id] started (#78): it moves to the top of Up Next, or joins it there. A played
     * episode played again isn't queued, as finishing it wouldn't take it off Up Next again.
     */
    suspend fun playNow(id: String) = reorder { ids ->
        if (id !in ids && dao.get(id)?.playedAt != null) ids else QueueOrder.playNow(ids, id)
    }

    private suspend fun reorder(change: suspend (List<String>) -> List<String>) = withLock {
        db.withTransaction {
            val ids = dao.queueIds()
            val next = change(ids)
            if (next != ids) next.forEachIndexed { i, id -> dao.setQueuePosition(id, i + 1L) }
        }
    }

    /**
     * Sets Up Next to exactly [ids] in this order (#70: another device's order), leaving out ids
     * that aren't episodes here.
     */
    suspend fun replaceQueue(ids: List<String>) = withLock {
        db.withTransaction {
            val known = ids.filter { dao.get(it) != null }
            for (id in dao.queueIds() - known.toSet()) dao.dequeue(id)
            known.forEachIndexed { i, id -> dao.setQueuePosition(id, i + 1L) }
        }
    }

    /**
     * Takes another device's played mark and position (#70). Unlike [setPlayed], marking played
     * keeps the position the other device had, and a played episode leaves Up Next as usual.
     */
    suspend fun applySynced(id: String, played: Boolean?, positionMs: Long?) {
        update(id) { episode ->
            episode.copy(
                playedAt = when (played) {
                    true -> episode.playedAt ?: System.currentTimeMillis()
                    false -> null
                    null -> episode.playedAt
                },
                positionMs = positionMs ?: episode.positionMs,
            )
        }
        if (played == true) dequeue(id)
    }

    /**
     * Takes another device's Recent time (#70): the episode shows in Recent as opened at
     * [openedAt], or leaves Recent with null, keeping everything else.
     */
    suspend fun applySyncedOpened(id: String, openedAt: Long?) = update(id) { it.copy(lastOpenedAt = openedAt) }

    suspend fun nextInQueue(currentId: String): Episode? = withLock { dao.nextInQueue(currentId)?.toEpisode() }

    /** Marks the episode played if it isn't already, e.g. when playback reaches the end. */
    suspend fun markPlayedIfNot(id: String) = withLock { dao.markPlayedIfNot(id, System.currentTimeMillis()) }

    /** Marks played (or unplayed) by hand; both start the episode over next time. */
    suspend fun setPlayed(id: String, played: Boolean) =
        withLock { dao.setPlayed(id, if (played) System.currentTimeMillis() else null) }

    /** [id]'s transcript from [source]: on-device by default, or the publisher's (in its own time, #56). */
    suspend fun loadTranscript(
        id: String,
        source: TranscriptSource = TranscriptSource.DEVICE,
    ): List<TranscriptSegment> = withContext(Dispatchers.IO) {
        val file = transcriptFile(id, source)
        if (!file.exists()) emptyList() else file.useLines { TranscriptCodec.decode(it) }
    }

    /**
     * Throws [id]'s on-device transcript away, with its translations and speaker state, so it is
     * transcribed again; a publisher transcript timed by it (#57) is redone too. The player's
     * Re-transcribe, the re-transcription queue (#46) and a re-download of different audio share
     * this, so all reset exactly the same things.
     */
    suspend fun resetDeviceTranscript(id: String) {
        replaceTranscript(id, emptyList())
        deleteTranslations(id)
        deleteSpeakerState(id)
        update(id) {
            val timedByThis = it.publisherEngine == PublisherTranscript.TIMED_ON_DEVICE
            it.copy(
                transcribedMs = 0,
                transcriptComplete = false,
                transcriptEngine = null,
                publisherEngine = if (timedByThis) null else it.publisherEngine,
                alignment = if (timedByThis) null else it.alignment,
            )
        }
    }

    /** Adds a phrase to the on-device transcript as it is recognized. */
    suspend fun appendSegment(id: String, segment: TranscriptSegment) = withContext(Dispatchers.IO) {
        transcriptFile(id, TranscriptSource.DEVICE).appendText(TranscriptCodec.encode(segment) + "\n")
    }

    /** Rewrites a transcript file, e.g. to drop a half-written tail before resuming. */
    suspend fun replaceTranscript(
        id: String,
        segments: List<TranscriptSegment>,
        source: TranscriptSource = TranscriptSource.DEVICE,
    ) = withContext(Dispatchers.IO) {
        transcriptFile(id, source).writeText(segments.joinToString("") { TranscriptCodec.encode(it) + "\n" })
    }

    /** Deletes every transcript of [id], from all sources, with their translations and speaker state. */
    suspend fun deleteTranscript(id: String) = withContext(Dispatchers.IO) {
        for (source in TranscriptSource.entries) {
            transcriptFile(id, source).delete()
            deleteTranslationFiles(id, source)
        }
        speakerFile(id).delete()
        voiceFile(id).delete()
        namesFile(id).delete()
        textTranscriptFile(id).delete()
    }

    /** Speaker tracking state of [id]'s on-device transcript (see `SpeakerTracker.snapshot`). */
    suspend fun loadSpeakerState(id: String): String? = withContext(Dispatchers.IO) {
        speakerFile(id).takeIf { it.exists() }?.readText()
    }

    suspend fun saveSpeakerState(id: String, snapshot: String) = withContext(Dispatchers.IO) {
        speakerFile(id).writeText(snapshot)
    }

    /** Deletes [id]'s speaker tracking state, phrase voices and speaker names. */
    suspend fun deleteSpeakerState(id: String) = withContext(Dispatchers.IO) {
        speakerFile(id).delete()
        voiceFile(id).delete()
        namesFile(id).delete()
    }

    private fun speakerFile(id: String) = File(speakerDir, "$id.json")

    /** Adds one phrase's voice to [id]'s voice file, for the final speaker pass (#41). */
    suspend fun appendVoice(id: String, voice: PhraseVoice) = withContext(Dispatchers.IO) {
        voiceFile(id).appendText(EpisodeSpeakers.encodeVoice(voice) + "\n")
    }

    suspend fun loadVoices(id: String): List<PhraseVoice> = withContext(Dispatchers.IO) {
        voiceFile(id).takeIf { it.exists() }?.useLines { EpisodeSpeakers.decodeVoices(it) }.orEmpty()
    }

    /** The names given to [id]'s speakers (#41). */
    suspend fun loadSpeakerNames(id: String): EpisodeSpeakers = withContext(Dispatchers.IO) {
        EpisodeSpeakers.decode(namesFile(id).takeIf { it.exists() }?.readText())
    }

    suspend fun saveSpeakerNames(id: String, speakers: EpisodeSpeakers) = withContext(Dispatchers.IO) {
        namesFile(id).writeText(speakers.encode())
    }

    /** The voices remembered for [podcastId]'s recurring speakers (#41). */
    suspend fun loadPodcastVoices(podcastId: Long): PodcastVoices = withContext(Dispatchers.IO) {
        PodcastVoices.decode(podcastVoiceFile(podcastId).takeIf { it.exists() }?.readText())
    }

    suspend fun savePodcastVoices(podcastId: Long, voices: PodcastVoices) = withContext(Dispatchers.IO) {
        podcastVoiceFile(podcastId).writeText(voices.encode())
    }

    /**
     * Who might be speaking in [id] (#77): the feed's people, author and descriptions of the show
     * and the episode, and the names the podcast's voices know ([learned]).
     */
    suspend fun speakerCandidates(id: String, learned: Collection<String>): List<IntroNames.Candidate> =
        withContext(Dispatchers.IO) {
            val episode = dao.get(id) ?: return@withContext emptyList()
            val podcast = episode.podcastId?.let { db.podcasts().get(it) }
            IntroNames.candidates(
                showPersons = FeedPerson.decode(podcast?.persons),
                episodePersons = FeedPerson.decode(episode.persons),
                author = podcast?.author,
                showDescription = podcast?.description,
                episodeDescription = episode.description,
                learned = learned,
                titles = listOfNotNull(podcast?.title, episode.title),
            )
        }

    suspend fun podcastTitle(podcastId: Long): String? = withContext(Dispatchers.IO) {
        db.podcasts().get(podcastId)?.title
    }

    /** The transcribed episodes of [podcastId] with speaker labels, for the naming report (#77). */
    suspend fun namingEntries(podcastId: Long): List<SpeakerReport.NamingEntry> = withContext(Dispatchers.IO) {
        dao.listForPodcast(podcastId).sortedBy { it.publishedAt ?: it.addedAt }.mapNotNull { e ->
            val speakers = loadSpeakerNames(e.id)
            val labels = loadTranscript(e.id).mapNotNull { it.speaker }.map { speakers.labelOf(it) }.toSet()
            if (labels.isEmpty()) null else SpeakerReport.NamingEntry(e.title, labels, speakers)
        }
    }

    private fun voiceFile(id: String) = File(speakerDir, "$id.voices")

    private fun namesFile(id: String) = File(speakerDir, "$id.names.json")

    private fun podcastVoiceFile(podcastId: Long) = File(podcastVoiceDir, "$podcastId.json")

    /** An untimed publisher transcript fetched before, or null ([TextTranscript]). */
    suspend fun loadTextTranscript(id: String): List<TranscriptParagraph>? = withContext(Dispatchers.IO) {
        textTranscriptFile(id).takeIf { it.exists() }?.let { TextTranscript.decode(it.readText()) }
    }

    suspend fun saveTextTranscript(id: String, paragraphs: List<TranscriptParagraph>) = withContext(Dispatchers.IO) {
        textTranscriptFile(id).writeText(TextTranscript.encode(paragraphs))
    }

    private fun textTranscriptFile(id: String) = File(textTranscriptDir, "$id.json")

    /** Saved translations of [id]'s [source] transcript into [language], by segment index. */
    suspend fun loadTranslations(
        id: String,
        language: String,
        source: TranscriptSource = TranscriptSource.DEVICE,
    ): Map<Int, String> = withContext(Dispatchers.IO) {
        val file = translationFile(id, language, source)
        if (!file.exists()) emptyMap() else file.useLines { TranslationCodec.decode(it) }
    }

    suspend fun appendTranslation(
        id: String,
        language: String,
        segmentIndex: Int,
        text: String,
        source: TranscriptSource = TranscriptSource.DEVICE,
    ) = withContext(Dispatchers.IO) {
        translationFile(id, language, source).appendText(TranslationCodec.encode(segmentIndex, text) + "\n")
    }

    /** Drops the translations of [id]'s [source] transcript, e.g. when it is redone. */
    suspend fun deleteTranslations(id: String, source: TranscriptSource = TranscriptSource.DEVICE) =
        withContext(Dispatchers.IO) { deleteTranslationFiles(id, source) }

    private fun deleteTranslationFiles(id: String, source: TranscriptSource) {
        val prefix = "$id${fileSuffix(source)}."
        translationDir.listFiles { f -> f.name.startsWith(prefix) }?.let { files -> for (f in files) f.delete() }
    }

    private fun translationFile(id: String, language: String, source: TranscriptSource) =
        File(translationDir, "$id${fileSuffix(source)}.$language.jsonl")

    private fun transcriptFile(id: String, source: TranscriptSource) =
        File(transcriptDir, "$id${fileSuffix(source)}.jsonl")

    /** On-device files keep their names from before sources were kept apart; the publisher's get a suffix. */
    private fun fileSuffix(source: TranscriptSource) = if (source == TranscriptSource.DEVICE) "" else "~${source.key}"

    fun idFor(uri: Uri): String = LocalFiles.episodeId(uri.toString())

    private suspend fun <T> withLock(block: suspend () -> T): T = withContext(Dispatchers.IO) {
        lock.withLock {
            importLegacyIndex()
            separateSources()
            block()
        }
    }

    /**
     * Before #57 a publisher transcript took the on-device slot (file and progress fields). Moves
     * each to the publisher's own file and fields, with its translations, once.
     */
    private suspend fun separateSources() {
        if (separated) return
        separated = true
        for (entity in dao.listWithPublisherInDeviceSlot()) {
            val publisher = TranscriptSource.PUBLISHER
            transcriptFile(entity.id, TranscriptSource.DEVICE).takeIf { it.exists() }
                ?.renameTo(transcriptFile(entity.id, publisher))
            translationDir.listFiles { f -> f.name.startsWith("${entity.id}.") }?.let { files ->
                for (f in files) {
                    f.renameTo(
                        File(
                            translationDir,
                            "${entity.id}${fileSuffix(publisher)}.${f.name.removePrefix("${entity.id}.")}",
                        ),
                    )
                }
            }
            dao.upsert(
                entity.copy(
                    publisherEngine = entity.transcriptEngine,
                    transcriptEngine = null,
                    transcribedMs = 0,
                    transcriptComplete = false,
                ),
            )
        }
    }

    private suspend fun importLegacyIndex() {
        if (imported) return
        imported = true
        if (!legacyIndex.exists()) return
        val episodes = LegacyLibrary.parse(legacyIndex.readText(), System.currentTimeMillis())
        db.withTransaction {
            for (episode in episodes) {
                if (dao.get(episode.id) == null) dao.upsert(episode)
            }
        }
        legacyIndex.renameTo(File(root, "episodes.json.imported"))
        DebugLog.i("Library", "Imported ${episodes.size} episodes from episodes.json")
    }

    /** Saves a local file's embedded cover (ID3/MP4 artwork), if any, and returns its file URI. */
    private fun embeddedArtwork(id: String, uri: Uri): String? = runCatching {
        val picture = MediaMetadataRetriever().use { r ->
            r.setDataSource(context, uri)
            r.embeddedPicture
        } ?: return@runCatching null
        val file = File(artworkDir, "$id.img")
        file.writeBytes(picture)
        Uri.fromFile(file).toString()
    }.getOrNull()

    private fun displayName(uri: Uri): String {
        val name = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
        return LocalFiles.title(name, uri.lastPathSegment, context.getString(R.string.library_untitled))
    }

    private fun EpisodeEntity.withChanges(episode: Episode) = copy(
        title = episode.title,
        localUri = episode.uri?.toString(),
        durationMs = episode.durationMs,
        positionMs = episode.positionMs,
        lastOpenedAt = episode.lastOpenedAt,
        transcribedMs = episode.transcribedMs,
        transcriptComplete = episode.transcriptComplete,
        playedAt = episode.playedAt,
        transcriptEngine = episode.transcriptEngine,
        alignment = episode.alignment,
        transcriptSource = episode.transcriptSource,
        languageOverride = episode.languageOverride,
        publisherEngine = episode.publisherEngine,
        publisherError = episode.publisherError,
        publisherRetryAt = episode.publisherRetryAt,
    )
}

/** Maps a stored row to the episode the UI and player work with. */
internal fun EpisodeEntity.toEpisode() = Episode(
    id = id,
    uri = localUri?.toUri(),
    title = title,
    durationMs = durationMs,
    positionMs = positionMs,
    lastOpenedAt = lastOpenedAt,
    transcribedMs = transcribedMs,
    transcriptComplete = transcriptComplete,
    podcastId = podcastId,
    publishedAt = publishedAt,
    audioUrl = audioUrl,
    description = description,
    playedAt = playedAt,
    download = download,
    downloadedBytes = downloadedBytes,
    audioBytes = audioBytes,
    downloadError = downloadError,
    queuePosition = queuePosition,
    artworkUrl = artworkUrl,
    transcriptEngine = transcriptEngine,
    transcriptUrl = transcriptUrl,
    transcriptType = transcriptType,
    textTranscriptUrl = textTranscriptUrl,
    textTranscriptType = textTranscriptType,
    transcriptSource = transcriptSource,
    languageOverride = languageOverride,
    publisherEngine = publisherEngine,
    publisherError = publisherError,
    publisherRetryAt = publisherRetryAt,
    chaptersUrl = chaptersUrl,
    alignment = alignment,
    audioKey = audioKey,
)
