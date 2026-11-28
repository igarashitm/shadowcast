package io.github.igarashitm.shadowcast.transcript

import io.github.igarashitm.shadowcast.ai.ModelGate
import io.github.igarashitm.shadowcast.audio.Phrase
import io.github.igarashitm.shadowcast.audio.splitAtQuietest
import io.github.igarashitm.shadowcast.debug.Logger
import io.github.igarashitm.shadowcast.speaker.SpeakerLabeling
import io.github.igarashitm.shadowcast.speaker.SpeakerTracker
import kotlinx.coroutines.delay

/** Recognizes one phrase at a time; implemented by the speech engine (see [MlKitTranscriber]). */
interface PhraseRecognizer {
    /** Recognizes [phrase] with [padMs] of silence sent before and after it. Errors are returned, not thrown. */
    suspend fun recognize(phrase: Phrase, padMs: Long): RecognitionResult

    /** Replaces the underlying recognizer after a busy model left it broken. */
    suspend fun reset()
}

/** What the recognizer returned for one phrase. */
class RecognitionResult(
    val text: String,
    val error: String?,
    val responses: String,
    /** When words appeared, for [WordTimingEstimator.firstWordFromProgress]. */
    val progress: List<RecognitionProgress>,
    val processingMs: Long,
    /** Silence sent before and after the phrase; [progress] spans it too. */
    val padMs: Long,
    /** True when the text came from partial results the recognizer discarded with NO_SPEECH_DETECTED. */
    val salvaged: Boolean = false,
) {
    val noSpeech: Boolean get() = error?.contains("NO_SPEECH") == true

    /** The model was busy or the recognizer broken by that; retrying with a new one helps. */
    val transient: Boolean get() = error?.let { it.contains("BUSY") || it.contains("INVALID_REQUEST") } == true
}

/**
 * Turns phrases into transcript segments with an engine that gives no word timestamps, working
 * around the recognizer's failure modes:
 * - NO_SPEECH_DETECTED for phrases that clearly contain speech: retry with silence around the
 *   audio (recognizers often need a moment of silence to start listening), then as two padded halves;
 * - text too sparse for the voiced span, when the Basic recognizer silently dropped most of a long
 *   phrase: recognize again in halves (see [SparseSplit]);
 * - a busy model (e.g. a lookup running): wait, recreate the recognizer and try again;
 * - errors in a row: stop instead of saving an empty transcript as complete.
 *
 * Segment and word indices continue from [resume]. Word times are estimated by [WordTimingEstimator].
 */
class PhraseTranscriber(
    private val recognizer: PhraseRecognizer,
    private val gate: ModelGate,
    resume: ResumePoint,
    private val log: Logger,
    private val clock: () -> Long = System::currentTimeMillis,
    private val corrector: NameCorrector? = null,
    private val speakers: SpeakerLabeling? = null,
) {
    private var segments = resume.nextSegmentIndex
    private var words = resume.nextWordIndex
    private var phrases = 0
    private var empty = 0
    private var errors = 0
    private var consecutiveErrors = 0
    private var lastError: String? = null
    private val onsets = OnsetCalibrator()

    val stats: TranscriptionStats get() = TranscriptionStats(phrases, empty, errors, lastError)

    /** Recognizes [phrase] and returns its segments: usually one, more when it had to be split. */
    suspend fun transcribe(phrase: Phrase): List<TranscriptSegment> =
        recognizeSplittingSparse(phrase, depth = 0, label = "").map { (part, result) ->
            labelled(part, corrected(segment(part, result)))
        }

    /** Gives [segment] the speaker of its audio, when speaker labels are on (see [SpeakerTracker]). */
    private fun labelled(phrase: Phrase, segment: TranscriptSegment): TranscriptSegment {
        val labeling = speakers ?: return segment
        if (segment.words.isEmpty()) return segment
        val started = clock()
        val embedding = try {
            labeling.embedder.embed(phrase.samples)
        } catch (e: Exception) {
            log.w("Speaker embedding failed for phrase at ${phrase.startMs} ms", e)
            null
        }
        val assignment = labeling.tracker.assign(embedding, phrase.endMs - phrase.startMs)
        log.i(
            "  speaker ${assignment.speaker ?: "-"} of ${labeling.tracker.count}" +
                (assignment.similarity?.let { " (similarity %.2f)".format(it) } ?: "") +
                " in ${clock() - started} ms",
        )
        return assignment.speaker?.let { segment.copy(speaker = SpeakerTracker.label(it)) } ?: segment
    }

    private fun corrected(segment: TranscriptSegment): TranscriptSegment {
        val (fixed, changes) = corrector?.correct(segment) ?: return segment
        for (change in changes) log.i("  name: \"${change.from}\" → \"${change.to}\" (from the episode's metadata)")
        return fixed
    }

    private suspend fun recognizeSplittingSparse(
        phrase: Phrase,
        depth: Int,
        label: String,
    ): List<Pair<Phrase, RecognitionResult>> {
        val whole = recognizeWithRetry(phrase, label)
        val single = whole.singleOrNull()?.second ?: return whole
        if (!SparseSplit.shouldSplit(single.text, phrase.voicedStartMs, phrase.voicedEndMs, depth)) return whole
        val halves = phrase.splitAtQuietest() ?: return whole
        val parts = recognizeSplittingSparse(halves.first, depth + 1, "$label (sparse 1/2)") +
            recognizeSplittingSparse(halves.second, depth + 1, "$label (sparse 2/2)")
        val wholeWords = WordTimingEstimator.tokenize(single.text).size
        val partWords = parts.sumOf { WordTimingEstimator.tokenize(it.second.text).size }
        val useParts = SparseSplit.preferParts(single.text, parts.map { it.second.text })
        log.i(
            "  sparse split ${phrase.startMs}-${phrase.endMs} ms: whole $wholeWords words, halves $partWords words; " +
                "using ${if (useParts) "halves" else "whole"}",
        )
        return if (useParts) parts else whole
    }

    private suspend fun recognizeWithRetry(phrase: Phrase, label: String): List<Pair<Phrase, RecognitionResult>> {
        val result = recognizeLogged(phrase, label = label, padMs = 0)
        if (result.text.isNotEmpty()) return listOf(phrase to result)

        val padded = recognizeLogged(phrase, label = "$label (retry, padded)", padMs = RETRY_PAD_MS)
        if (padded.text.isNotEmpty()) return listOf(phrase to padded)

        val halves = phrase.splitAtQuietest() ?: return listOf(phrase to padded)
        return listOf(
            halves.first to recognizeLogged(halves.first, "$label (retry 1/2)", RETRY_PAD_MS),
            halves.second to recognizeLogged(halves.second, "$label (retry 2/2)", RETRY_PAD_MS),
        )
    }

    private suspend fun recognizeLogged(phrase: Phrase, label: String, padMs: Long): RecognitionResult {
        val started = clock()
        var result = gate.withModel { recognizer.recognize(phrase, padMs) }
        var attempt = 0
        while (result.transient && attempt < MAX_TRANSIENT_RETRIES) {
            attempt++
            log.w("Model busy (${result.error}); retry $attempt in ${attempt}s with a new recognizer")
            delay(1_000L * attempt)
            recognizer.reset()
            result = gate.withModel { recognizer.recognize(phrase, padMs) }
        }
        val elapsed = clock() - started
        phrases++
        log.i(
            "Phrase #$phrases$label ${phrase.startMs}-${phrase.endMs} ms " +
                "(voiced ${phrase.voicedStartMs}-${phrase.voicedEndMs}), " +
                "recognized in $elapsed ms for ${phrase.endMs - phrase.startMs} ms audio: " +
                (result.error?.let { "ERROR $it" } ?: "\"${result.text.take(80)}\"") +
                (if (result.salvaged) " (kept partial text after NO_SPEECH)" else "") +
                " [responses: ${result.responses}]",
        )
        when {
            result.error == null -> consecutiveErrors = 0

            result.noSpeech -> lastError = result.error

            else -> {
                errors++
                consecutiveErrors++
                lastError = result.error
                if (consecutiveErrors >= MAX_CONSECUTIVE_ERRORS) {
                    // Something systematic (permission, engine failure): stop instead of running through
                    // the whole episode and saving an empty transcript as "complete".
                    throw IllegalStateException("Speech recognition keeps failing: ${result.error}")
                }
            }
        }
        return result
    }

    private fun segment(phrase: Phrase, result: RecognitionResult): TranscriptSegment {
        // Words are spread over the voiced span; partial results that show music before a word move it later.
        val timed = estimateWords(phrase, result)
        val segmentIndex = segments++
        if (timed.isEmpty()) {
            // Keep a visible gap so playback highlighting doesn't stick to the previous phrase.
            empty++
            return TranscriptSegment(segmentIndex, phrase.startMs, phrase.endMs, emptyList())
        }
        val segmentWords = timed.map { (word, startMs) ->
            TranscriptWord(index = words++, text = word, startMs = startMs, segmentIndex = segmentIndex)
        }
        return TranscriptSegment(segmentIndex, segmentWords.first().startMs, phrase.endMs, segmentWords)
    }

    private fun estimateWords(phrase: Phrase, result: RecognitionResult): List<Pair<String, Long>> {
        val audioStartMs = phrase.startMs - result.padMs
        val audioEndMs = phrase.endMs + result.padMs
        val lagMs = onsets.lagMs
        val checkpoints = WordTimingEstimator.checkpoints(
            result.progress,
            result.processingMs,
            audioStartMs,
            audioEndMs,
            lagMs,
        )
        val estimate = WordTimingEstimator.estimate(
            result.text,
            phrase.startMs,
            phrase.voicedStartMs,
            phrase.voicedEndMs,
            checkpoints,
        )
        for (anchor in estimate.anchors) {
            log.i(
                "  gap before word ${anchor.wordIndex} \"${estimate.words[anchor.wordIndex].first}\": " +
                    "anchored at ${anchor.ms} ms, spread had it at ${anchor.spreadMs} ms (recognizer lag ~$lagMs ms)",
            )
        }
        if (WordTimingEstimator.isSparse(result.text, phrase.voicedStartMs, phrase.voicedEndMs)) {
            log.i(
                "  sparse: ${estimate.words.size} words in ${phrase.voicedEndMs - phrase.voicedStartMs} ms voiced, " +
                    "placed ${estimate.words.first().second}-${estimate.words.last().second} ms" +
                    if (checkpoints.isEmpty()) " (no partials)" else "",
            )
        } else {
            WordTimingEstimator.firstWordFromProgress(result.progress, result.processingMs, audioStartMs, audioEndMs)
                ?.let { onsets.learn(it.coerceIn(phrase.startMs, phrase.endMs), phrase.voicedStartMs) }
        }
        return estimate.words
    }

    companion object {
        const val RETRY_PAD_MS = 400L
        const val MAX_CONSECUTIVE_ERRORS = 3
        const val MAX_TRANSIENT_RETRIES = 5
    }
}
