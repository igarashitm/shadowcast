package io.github.igarashitm.shadowcast.benchmark

import android.content.Context
import io.github.igarashitm.shadowcast.audio.AudioDecoder
import io.github.igarashitm.shadowcast.audio.Phrase
import io.github.igarashitm.shadowcast.audio.PhraseSegmenter
import io.github.igarashitm.shadowcast.data.Episode
import io.github.igarashitm.shadowcast.speaker.EmbeddingWindow
import io.github.igarashitm.shadowcast.speaker.PhraseVoice
import io.github.igarashitm.shadowcast.speaker.SherpaSpeakerEmbedder
import io.github.igarashitm.shadowcast.speaker.SpeakerClustering
import io.github.igarashitm.shadowcast.speaker.SpeakerReport
import io.github.igarashitm.shadowcast.speaker.SpeakerScore
import io.github.igarashitm.shadowcast.transcript.TranscriptSegment
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.withContext

/**
 * Runs the debug Speaker report (#41) on a device: cuts the first [limitMs] of an episode into
 * phrases with the app's segmenter, embeds each with the speaker model (timed, for the load
 * question), and scores clusters against the publisher's speakers ([SpeakerReport]). It
 * recomputes the embeddings, so it works on any episode with a publisher transcript that names
 * speakers, transcribed or not.
 */
class SpeakerReportRunner(private val context: Context) {
    suspend fun run(
        episode: Episode,
        model: File,
        publisher: List<TranscriptSegment>,
        limitMs: Long = 20 * 60_000L,
        startMs: Long = 0,
    ): String = withContext(Dispatchers.Default) {
        val uri = requireNotNull(episode.uri) { "The episode isn't downloaded" }
        val phrases = mutableListOf<PhraseVoice>()
        var embeddingMs = 0L
        var audioMs = 0L
        var fullMs = 0L
        var fullPhrases = 0
        val agreement = mutableListOf<Float>()
        SherpaSpeakerEmbedder(model).use { embedder ->
            val segmenter = PhraseSegmenter(startMs = startMs)
            var position = 0L
            suspend fun embed(phrase: Phrase) {
                val started = System.currentTimeMillis()
                val embedding = embedder.embed(EmbeddingWindow.middle(phrase.samples))
                embeddingMs += System.currentTimeMillis() - started
                audioMs += phrase.endMs - phrase.startMs
                if (fullPhrases < FULL_PHRASES && phrase.endMs - phrase.startMs > EmbeddingWindow.MAX_MS) {
                    val fullStarted = System.currentTimeMillis()
                    val full = embedder.embed(phrase.samples)
                    fullMs += System.currentTimeMillis() - fullStarted
                    fullPhrases++
                    if (full != null && embedding != null) {
                        agreement +=
                            SpeakerClustering.dot(
                                SpeakerClustering.normalized(full),
                                SpeakerClustering.normalized(embedding),
                            )
                    }
                }
                phrases += PhraseVoice(phrases.size, phrase.startMs, phrase.endMs, embedding)
            }
            AudioDecoder.decode(context, uri, startMs).takeWhile { position < limitMs }.collect { pcm ->
                position += pcm.size / SAMPLES_PER_MS
                for (phrase in segmenter.feed(pcm)) embed(phrase)
            }
            for (phrase in segmenter.flush()) embed(phrase)
        }
        SpeakerReport.format(
            episode.title,
            phrases,
            SpeakerScore.truthFor(phrases, publisher),
            SpeakerReport.Load(
                phrases.size,
                embeddingMs,
                audioMs,
                fullPhrases = fullPhrases,
                fullMs = fullMs,
                windowAgreement = agreement.takeIf { it.isNotEmpty() }?.average(),
            ),
        )
    }

    private companion object {
        const val SAMPLES_PER_MS = 16

        /** Long phrases also embedded whole, to compare cost and agreement with the window. */
        const val FULL_PHRASES = 30
    }
}
