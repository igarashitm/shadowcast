package io.github.igarashitm.shadowcast.speaker

import android.content.Context
import io.github.igarashitm.shadowcast.audio.AudioDecoder
import io.github.igarashitm.shadowcast.data.Episode
import io.github.igarashitm.shadowcast.data.EpisodeStore
import io.github.igarashitm.shadowcast.debug.DebugLog
import io.github.igarashitm.shadowcast.transcript.TranscriptSegment
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The speaker work around a transcript (#41), shared by the player and transcribing ahead: the
 * final pass after transcription ([finish]), renames that last and teach the podcast's voices
 * ([rename]), and "Not this person" ([reject]). Glue over [SpeakerFinal], which holds the logic.
 */
class SpeakerPass(private val context: Context, private val store: EpisodeStore) {
    private val lock = Mutex()

    /**
     * Relabels [episode]'s finished transcript from all its phrase voices, embedding the phrases
     * that waited first (with [model]), and names speakers from [publisher] (in audio time) and the
     * podcast's voices. Returns the transcript when it changed, else null.
     */
    suspend fun finish(
        episode: Episode,
        model: File?,
        publisher: List<TranscriptSegment>,
        settings: ClusterSettings = ClusterSettings(),
    ): List<TranscriptSegment>? = lock.withLock {
        val id = episode.id
        var voices = store.loadVoices(id)
        if (voices.isEmpty()) return@withLock null
        voices = embedDeferred(episode, voices, model)
        val segments = store.loadTranscript(id)
        val podcastVoices = episode.podcastId?.let { store.loadPodcastVoices(it) } ?: PodcastVoices()
        val candidates = store.speakerCandidates(id, podcastVoices.voices.map { it.name })
        val started = System.currentTimeMillis()
        val result = withContext(Dispatchers.Default) {
            SpeakerFinal.compute(
                voices,
                segments,
                store.loadSpeakerNames(id),
                publisher,
                podcastVoices,
                settings,
                candidates,
            )
        }
        DebugLog.i(
            TAG,
            "Final speaker pass for \"${episode.title}\": ${result.clusters} speakers " +
                "from ${voices.size} phrases, " +
                "${result.relabelled.size} relabelled, names ${result.speakers.names}, " +
                "in ${System.currentTimeMillis() - started} ms",
        )
        logNaming(episode, candidates, result)
        store.saveSpeakerNames(id, result.speakers)
        episode.podcastId?.let { podcast ->
            store.savePodcastVoices(podcast, podcastVoices.learn(id, result.learned))
        }
        if (result.relabelled.isEmpty()) return@withLock null
        val updated = segments.map { s -> result.relabelled[s.index]?.let { s.copy(speaker = it) } ?: s }
        store.replaceTranscript(id, updated)
        updated
    }

    /**
     * How the names were decided (#77): the candidates' count, each introduction found (pattern,
     * phrase index, candidate; never the transcript's words) and what each label ended up with.
     */
    private fun logNaming(episode: Episode, candidates: List<IntroNames.Candidate>, result: SpeakerFinal.Result) {
        val found = result.introFindings.joinToString("; ") { f ->
            "${f.label}: \"${f.pattern}\" in phrase ${f.phrase} → ${f.candidate.name}" +
                if (f.candidate.fromFeed) "" else " (known voice)"
        }
        val sources = result.speakers.names.keys.sorted().joinToString(", ") { label ->
            "$label ${result.speakers.auto[label] ?: "user"}"
        }
        DebugLog.i(
            TAG,
            "Naming \"${episode.title}\": ${candidates.size} candidates " +
                "(${candidates.count { it.host && it.fromFeed }} hosts from the feed); " +
                "introductions: ${found.ifEmpty { "none" }}; names by $sources" +
                (result.eliminated?.let { "; $it by elimination" } ?: ""),
        )
    }

    /** Renames [from] to [to] in [episode] for good, and teaches the podcast that voice. */
    suspend fun rename(episode: Episode, from: String, to: String, segments: List<TranscriptSegment>) = lock.withLock {
        val names = store.loadSpeakerNames(episode.id)
        val next = names.named(names.labelOf(from), to.trim())
        store.saveSpeakerNames(episode.id, next)
        learn(episode, next, segments)
    }

    /** [shown] isn't who the app thought: back to its label, and never that name for it again. */
    suspend fun reject(episode: Episode, shown: String, segments: List<TranscriptSegment>): String = lock.withLock {
        val names = store.loadSpeakerNames(episode.id)
        val label = names.labelOf(shown)
        val next = names.rejectedName(label, shown)
        store.saveSpeakerNames(episode.id, next)
        learn(episode, next, segments.map { if (it.speaker == shown) it.copy(speaker = label) else it })
        DebugLog.i(TAG, "\"$label\" in \"${episode.title}\" isn't $shown")
        label
    }

    suspend fun names(episode: Episode): EpisodeSpeakers = store.loadSpeakerNames(episode.id)

    suspend fun saveNames(episode: Episode, speakers: EpisodeSpeakers) = store.saveSpeakerNames(episode.id, speakers)

    suspend fun podcastVoices(episode: Episode): PodcastVoices =
        episode.podcastId?.let { store.loadPodcastVoices(it) } ?: PodcastVoices()

    private suspend fun learn(episode: Episode, speakers: EpisodeSpeakers, segments: List<TranscriptSegment>) {
        val podcast = episode.podcastId ?: return
        val learned = SpeakerFinal.learnedFrom(store.loadVoices(episode.id), segments, speakers)
        store.savePodcastVoices(podcast, store.loadPodcastVoices(podcast).learn(episode.id, learned))
        DebugLog.i(TAG, "Podcast voices learned from \"${episode.title}\": ${learned.mapValues { it.value.size }}")
    }

    /** Embeds the phrases transcription left without an embedding ([EmbeddingPacer]), from the audio. */
    private suspend fun embedDeferred(episode: Episode, voices: List<PhraseVoice>, model: File?): List<PhraseVoice> {
        val pending = voices.filter { it.embedding == null && it.durationMs >= MIN_EMBED_MS }
        val uri = episode.uri
        if (pending.isEmpty() || model == null || uri == null) return voices
        val started = System.currentTimeMillis()
        val embedded = HashMap<Pair<Long, Long>, FloatArray>()
        try {
            withContext(Dispatchers.Default) {
                SherpaSpeakerEmbedder(model).use { embedder ->
                    val windows = pending.associateBy { EmbeddingWindow.middle(it.startMs, it.endMs) }
                    val from = windows.keys.minOf { it.first }
                    val collector = WindowCollector(from, windows.keys.toList())
                    AudioDecoder.decode(context, uri, from).takeWhile { !collector.done }.collect { chunk ->
                        for ((window, samples) in collector.feed(chunk)) {
                            val phrase = windows.getValue(window)
                            embedder.embed(samples)?.let { embedded[phrase.startMs to phrase.endMs] = it }
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DebugLog.w(TAG, "Embedding the deferred phrases of \"${episode.title}\" failed", e)
        }
        val updated = voices.map { v ->
            embedded[v.startMs to v.endMs]?.let { PhraseVoice(v.segmentIndex, v.startMs, v.endMs, it) }
                ?: v
        }
        for (v in updated) if (embedded.containsKey(v.startMs to v.endMs)) store.appendVoice(episode.id, v)
        DebugLog.i(
            TAG,
            "Embedded ${embedded.size} of ${pending.size} deferred phrases in ${System.currentTimeMillis() - started} ms",
        )
        return updated
    }

    private companion object {
        const val TAG = "Speakers"
        const val MIN_EMBED_MS = 1_000L
    }
}
