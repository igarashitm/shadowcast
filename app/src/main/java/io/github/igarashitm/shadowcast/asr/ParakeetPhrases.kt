package io.github.igarashitm.shadowcast.asr

import io.github.igarashitm.shadowcast.audio.Phrase
import io.github.igarashitm.shadowcast.debug.Logger
import io.github.igarashitm.shadowcast.transcript.ResumePoint
import io.github.igarashitm.shadowcast.transcript.SegmentFinisher
import io.github.igarashitm.shadowcast.transcript.TranscriptSegment
import io.github.igarashitm.shadowcast.transcript.TranscriptWord
import io.github.igarashitm.shadowcast.transcript.TranscriptionStats
import io.github.igarashitm.shadowcast.transcript.WordTimingEstimator
import kotlinx.coroutines.CancellationException

/** What a transducer recognized in one phrase: the text and its tokens with their times in seconds. */
class RecognizedTokens(
    val text: String,
    val tokens: List<String>,
    val timestampsSec: FloatArray,
    val durationsSec: FloatArray?,
    /** How long recognizing itself took, without any wait for its turn; null where nobody measured it. */
    val recognizedMs: Long? = null,
)

/** Recognizes one phrase of 16 kHz samples; sherpa-onnx on a device, a fake in tests. */
fun interface TokenRecognizer {
    suspend fun recognize(samples: ShortArray): RecognizedTokens
}

/**
 * Turns phrases into transcript segments with Parakeet (#40). Unlike ML Kit, the model gives every
 * token a time, so words get measured times ([TokenWords]); the estimator is only a fallback for a
 * phrase whose timestamps are missing, which is logged. ML Kit's retry ladder (splitting sparse
 * phrases, lead-ins, silence padding) works around ML Kit dropping words and has no place here.
 *
 * Each phrase logs how long recognition took and its real-time factor, next to the speaker
 * labelling time [SegmentFinisher] logs, so the load of both can be compared (#41). [speed] gets
 * every phrase, and [slowFactor] (a debug switch) multiplies the measured time to try the slow
 * path on a fast device. Time a phrase waited while a lookup had the memory isn't the recognizer's,
 * so it's logged but not counted.
 */
class ParakeetPhrases(
    private val recognizer: TokenRecognizer,
    resume: ResumePoint,
    private val finisher: SegmentFinisher,
    private val log: Logger,
    val speed: SpeedWatch = SpeedWatch(),
    private val clock: () -> Long = System::currentTimeMillis,
    private val slowFactor: Double = 1.0,
) {
    private var segments = resume.nextSegmentIndex
    private var words = resume.nextWordIndex
    private var phrases = 0
    private var empty = 0
    private var errors = 0
    private var lastError: String? = null
    private var estimated = 0

    val stats: TranscriptionStats get() = TranscriptionStats(phrases, empty, errors, lastError)

    /** Phrases whose word times had to be estimated. */
    val estimatedPhrases: Int get() = estimated

    /** One phrase's segment, and whether the recognizer just turned out too slow ([SpeedWatch]). */
    data class Result(val segment: TranscriptSegment, val slow: Boolean)

    suspend fun transcribe(phrase: Phrase): Result {
        phrases++
        val started = clock()
        val recognized = try {
            recognizer.recognize(phrase.samples)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errors++
            lastError = e.message ?: e.javaClass.simpleName
            log.w("Recognition failed for phrase at ${phrase.startMs} ms", e)
            null
        }
        val elapsedMs = clock() - started
        val ownMs = recognized?.recognizedMs ?: elapsedMs
        val tookMs = (ownMs * slowFactor).toLong()
        val audioMs = phrase.endMs - phrase.startMs
        val slow = speed.add(audioMs, tookMs)
        val timed = recognized?.let { timedWords(phrase, it) }.orEmpty()
        log.i(
            "Phrase ${phrase.startMs}–${phrase.endMs} ms: ${timed.size} words, recognized in $tookMs ms" +
                (if (audioMs > 0) " (RTF %.2f)".format(tookMs.toDouble() / audioMs) else "") +
                (if (elapsedMs - ownMs >= LOGGED_WAIT_MS) ", after waiting ${elapsedMs - ownMs} ms" else ""),
        )
        if (slow) log.w("Recognition is slow: RTF %.2f over the last phrases".format(speed.recentFactor ?: 0.0))
        val index = segments++
        if (timed.isEmpty()) {
            empty++
            return Result(TranscriptSegment(index, phrase.startMs, phrase.endMs, emptyList()), slow)
        }
        val segmentWords = timed.map { TranscriptWord(words++, it.first, it.second, index) }
        val segment = TranscriptSegment(index, segmentWords.first().startMs, phrase.endMs, segmentWords)
        return Result(finisher.finish(phrase, segment, tookMs), slow)
    }

    private fun timedWords(phrase: Phrase, recognized: RecognizedTokens): List<Pair<String, Long>> {
        if (recognized.text.isBlank()) return emptyList()
        val measured = TokenWords.words(
            recognized.tokens,
            recognized.timestampsSec,
            recognized.durationsSec,
            phrase.startMs,
            phrase.endMs,
        )
        if (measured != null && measured.isNotEmpty()) return measured.map { it.text to it.startMs }
        estimated++
        log.w(
            "No token timestamps for phrase at ${phrase.startMs} ms (${recognized.tokens.size} tokens, " +
                "${recognized.timestampsSec.size} times); estimating its word times",
        )
        return WordTimingEstimator.estimate(
            recognized.text,
            phrase.startMs,
            phrase.voicedStartMs,
            phrase.voicedEndMs,
        ).words
    }

    private companion object {
        const val LOGGED_WAIT_MS = 100L
    }
}
