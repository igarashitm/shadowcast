package io.github.igarashitm.shadowcast.transcript

import io.github.igarashitm.shadowcast.ai.ModelGate
import io.github.igarashitm.shadowcast.audio.Phrase
import io.github.igarashitm.shadowcast.audio.slice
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
data class RecognitionResult(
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
    /**
     * Real audio sent before the phrase ([LeadIn]); [progress] spans it too. Its words are already
     * removed from [text] and from the word counts in [progress]. Such results don't teach
     * [OnsetCalibrator]: their first kept word follows speech, so its delay isn't the onset lag.
     */
    val leadInMs: Long = 0,
    /** Real audio sent after the phrase, because a retry cut the phrase short; [progress] spans it too. */
    val tailMs: Long = 0,
) {
    val noSpeech: Boolean get() = error?.contains("NO_SPEECH") == true

    /** The model was busy or the recognizer broken by that; retrying with a new one helps. */
    val transient: Boolean get() = error?.let { it.contains("BUSY") || it.contains("INVALID_REQUEST") } == true

    val wordCount: Int get() = WordTimingEstimator.tokenize(text).size

    /** The audio [progress] spans for [phrase]: padding, lead-in and tail included. */
    fun audioStartMs(phrase: Phrase): Long = phrase.startMs - padMs - leadInMs

    fun audioEndMs(phrase: Phrase): Long = phrase.endMs + padMs + tailMs
}

/**
 * Turns phrases into transcript segments with an engine that gives no word timestamps, working
 * around the recognizer's failure modes:
 * - NO_SPEECH_DETECTED for phrases that clearly contain speech: retry with the audio before the
 *   phrase sent ahead of it ([LeadIn]), then with silence around the audio, then as two halves;
 * - text too sparse for the voiced span, when the Basic recognizer silently dropped most of a long
 *   phrase: recognize again in halves (see [SparseSplit]), each half first with a lead-in, since
 *   a half usually starts mid-sentence, which Basic handles worst;
 * - a retried piece is recognized both with and without its lead-in, keeping the result with more
 *   words (plain on a tie, its timing being more reliable);
 * - a phrase that ended in NO_SPEECH after some words: the rest is recognized again with the words
 *   heard as its lead-in ("remainder"); a phrase whose first word came well after its voiced start
 *   ("head"): the start is recognized again with the audio before it. At most one of each per
 *   phrase, and neither splits further, which bounds the cost;
 * - a busy model (e.g. a lookup running): wait, recreate the recognizer and try again;
 * - errors in a row: stop instead of saving an empty transcript as complete.
 *
 * Segment and word indices continue from [resume]. Word times are estimated by [WordTimingEstimator].
 * A lead-in retry falls back to the silence-padded ladder when it still finds no words of the
 * piece's own; [leadInMs] tunes how much audio it sends.
 */
class PhraseTranscriber(
    private val recognizer: PhraseRecognizer,
    private val gate: ModelGate,
    resume: ResumePoint,
    private val log: Logger,
    private val clock: () -> Long = System::currentTimeMillis,
    private val corrector: NameCorrector? = null,
    private val speakers: SpeakerLabeling? = null,
    private val leadInMs: Long = LEAD_IN_MS,
) {
    private var segments = resume.nextSegmentIndex
    private var words = resume.nextWordIndex
    private var phrases = 0
    private var empty = 0
    private var errors = 0
    private var consecutiveErrors = 0
    private var lastError: String? = null
    private val onsets = OnsetCalibrator()
    private val leadInTokens = (leadInMs / MS_PER_KNOWN_TOKEN).toInt().coerceAtLeast(1)
    private var previous: LeadIn? = null

    val stats: TranscriptionStats get() = TranscriptionStats(phrases, empty, errors, lastError)

    /** Recognizes [phrase] and returns its segments: usually one, more when it had to be split. */
    suspend fun transcribe(phrase: Phrase): List<TranscriptSegment> {
        val before = previous?.takeIf { it.endMs == phrase.startMs }
        val parts = recovered(recognizeSplittingSparse(phrase, depth = 0, label = "", before), before)
        previous = leadInAfter(before, phrase, parts.joinToString(" ") { it.second.text })
        return parts.map { (part, result) -> labelled(part, corrected(segment(part, result))) }
    }

    private fun leadInAfter(before: LeadIn?, phrase: Phrase, text: String): LeadIn? = if (leadInMs <= 0) {
        null
    } else {
        LeadIn.after(before, phrase.samples, phrase.startMs, phrase.endMs, text, leadInMs, leadInTokens)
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
        before: LeadIn?,
    ): List<Pair<Phrase, RecognitionResult>> {
        val whole = recognizeWithRetry(phrase, label, before, piece = depth > 0)
        val single = whole.singleOrNull()?.second ?: return whole
        if (!SparseSplit.shouldSplit(single.text, phrase.voicedStartMs, phrase.voicedEndMs, depth)) return whole
        val halves = phrase.splitAtQuietest() ?: return whole
        val first = recognizeSplittingSparse(halves.first, depth + 1, "$label (sparse 1/2)", before)
        val firstText = first.joinToString(" ") { it.second.text }
        val parts = first +
            recognizeSplittingSparse(
                halves.second,
                depth + 1,
                "$label (sparse 2/2)",
                leadInAfter(before, halves.first, firstText),
            )
        val wholeWords = WordTimingEstimator.tokenize(single.text).size
        val partWords = parts.sumOf { WordTimingEstimator.tokenize(it.second.text).size }
        val useParts = SparseSplit.preferParts(single.text, parts.map { it.second.text })
        log.i(
            "  sparse split ${phrase.startMs}-${phrase.endMs} ms: whole $wholeWords words, halves $partWords words; " +
                "using ${if (useParts) "halves" else "whole"}",
        )
        return if (useParts) parts else whole
    }

    /**
     * Recognizes [phrase], retrying when it finds no words. [leadIn] is the audio right before it,
     * or null when there is none to send. A [piece] of a split phrase tries its lead-in first, since
     * it most likely starts mid-sentence; a whole phrase tries it after recognizing on its own found
     * no speech (other errors aren't about where the audio starts).
     */
    private suspend fun recognizeWithRetry(
        phrase: Phrase,
        label: String,
        leadIn: LeadIn?,
        piece: Boolean,
    ): List<Pair<Phrase, RecognitionResult>> {
        val result = if (piece && leadIn != null) {
            val led =
                recognizeLogged(phrase, label = "$label (lead-in)", padMs = 0, leadIn = leadIn, reason = "both-choice")
            better(phrase, led, recognizeLogged(phrase, label = label, padMs = 0))
        } else {
            recognizeLogged(phrase, label = label, padMs = 0)
        }
        if (result.text.isNotEmpty()) return listOf(phrase to result)

        if (!piece && leadIn != null && result.noSpeech) {
            val led = recognizeLogged(phrase, label = "$label (retry, lead-in)", padMs = 0, leadIn = leadIn)
            if (led.text.isNotEmpty()) return listOf(phrase to led)
        }

        val padded = recognizeLogged(phrase, label = "$label (retry, padded)", padMs = RETRY_PAD_MS)
        if (padded.text.isNotEmpty()) return listOf(phrase to padded)

        val halves = phrase.splitAtQuietest() ?: return listOf(phrase to padded)
        val first = recognizeHalf(halves.first, "$label (retry 1/2)", leadIn)
        val second = recognizeHalf(halves.second, "$label (retry 2/2)", leadInAfter(leadIn, halves.first, first.text))
        return listOf(halves.first to first, halves.second to second)
    }

    private suspend fun recognizeHalf(half: Phrase, label: String, before: LeadIn?): RecognitionResult {
        val padded = recognizeLogged(half, label, RETRY_PAD_MS)
        if (before == null) return padded
        val led = recognizeLogged(half, "$label (lead-in)", padMs = 0, leadIn = before, reason = "both-choice")
        return better(half, led, padded)
    }

    /** The result with more words after stripping, [plain] on a tie (its timing needs no lead-in). */
    private fun better(phrase: Phrase, led: RecognitionResult, plain: RecognitionResult): RecognitionResult {
        val useLed = led.wordCount > plain.wordCount
        log.i(
            "  both-choice ${phrase.startMs}-${phrase.endMs} ms: lead-in ${led.wordCount} words, " +
                "plain ${plain.wordCount} words; using ${if (useLed) "lead-in" else "plain"}",
        )
        return if (useLed) led else plain
    }

    /**
     * Recovers speech the recognizer dropped at the edges of [parts]: a missed head ([head]) and the
     * rest after a NO_SPEECH that kept some words ([remainder]), each at most once per phrase.
     * [before] is the audio right before the phrase; each part extends it for the next.
     */
    private suspend fun recovered(
        parts: List<Pair<Phrase, RecognitionResult>>,
        before: LeadIn?,
    ): List<Pair<Phrase, RecognitionResult>> {
        if (leadInMs <= 0) return parts
        var context = before
        var headTried = false
        var remainderTried = false
        val out = mutableListOf<Pair<Phrase, RecognitionResult>>()
        for ((part, result) in parts) {
            var pieces = listOf(part to result)
            val headContext = context
            if (!headTried && headContext != null && result.wordCount > 0) {
                head(part, result, headContext)?.let { (found, attempted) ->
                    headTried = attempted
                    pieces = found ?: pieces
                }
            }
            if (!remainderTried && result.salvaged) {
                val (last, lastResult) = pieces.last()
                val contextBeforeLast = pieces.dropLast(1).fold(context) { c, (p, r) -> leadInAfter(c, p, r.text) }
                remainder(last, lastResult, contextBeforeLast)?.let { (found, attempted) ->
                    remainderTried = attempted
                    if (found != null) pieces = pieces.dropLast(1) + found
                }
            }
            out += pieces
            context = pieces.fold(context) { c, (p, r) -> leadInAfter(c, p, r.text) }
        }
        return out
    }

    /**
     * When the first word of [result] came well after [part]'s voiced start, Basic probably missed
     * the start: recognizes [part] up to that word again, with [context] as its lead-in. Returns the
     * head and the rest as two pieces, or null pieces when nothing was found; null when not tried.
     */
    private suspend fun head(
        part: Phrase,
        result: RecognitionResult,
        context: LeadIn,
    ): Pair<List<Pair<Phrase, RecognitionResult>>?, Boolean>? {
        val firstMs = firstWordAnchor(part, result) ?: return null
        if (firstMs - part.voicedStartMs < MIN_RECOVERY_MS) return null
        val head = part.slice(part.startMs, firstMs)
        val found = recognizeLogged(head, " (head)", padMs = 0, leadIn = context, reason = "head")
        if (found.text.isEmpty()) return null to true
        val rest = part.slice(firstMs, part.endMs)
        val restResult = result.copy(leadInMs = result.leadInMs + (firstMs - part.startMs))
        return listOf(head to found, rest to restResult) to true
    }

    /** Where [result]'s first word was anchored after a gap, if it was ([WordTimingEstimator.estimate]). */
    private fun firstWordAnchor(part: Phrase, result: RecognitionResult): Long? {
        val checkpoints = WordTimingEstimator.checkpoints(
            result.progress,
            result.processingMs,
            result.audioStartMs(part),
            result.audioEndMs(part),
            onsets.lagMs,
        )
        return WordTimingEstimator.estimate(
            result.text,
            part.startMs,
            part.voicedStartMs,
            part.voicedEndMs,
            checkpoints,
        )
            .anchors.firstOrNull { it.wordIndex == 0 }?.ms
    }

    /**
     * After NO_SPEECH kept some words, recognizes the rest of [part] from where they end, with the
     * audio up to there as the lead-in: its words are known exactly, so stripping them is reliable.
     * Returns the kept words and the recovered rest as two pieces, or null pieces when nothing was
     * found; null when there was no voiced rest worth trying.
     */
    private suspend fun remainder(
        part: Phrase,
        result: RecognitionResult,
        context: LeadIn?,
    ): Pair<List<Pair<Phrase, RecognitionResult>>?, Boolean>? {
        val cutMs = LeadInTiming.lastWordStart(
            result.progress,
            result.processingMs,
            result.audioStartMs(part),
            result.audioEndMs(part),
            onsets.lagMs,
        )?.coerceIn(part.startMs, part.endMs) ?: return null
        if (part.voicedEndMs - maxOf(cutMs, part.voicedStartMs) < MIN_RECOVERY_MS) return null
        val kept = part.slice(part.startMs, cutMs)
        val rest = part.slice(cutMs, part.endMs)
        val leadIn = leadInAfter(context, kept, result.text) ?: return null
        val found = recognizeLogged(rest, " (remainder)", padMs = 0, leadIn = leadIn, reason = "remainder")
        if (found.text.isEmpty()) return null to true
        val keptResult = result.copy(tailMs = result.tailMs + (part.endMs - cutMs))
        return listOf(kept to keptResult, rest to found) to true
    }

    /**
     * Recognizes [phrase], with [leadIn] sent ahead of it when given and its words removed again;
     * [reason] tags the lead-in log line (both-choice, remainder, head).
     */
    private suspend fun recognizeLogged(
        phrase: Phrase,
        label: String,
        padMs: Long,
        leadIn: LeadIn? = null,
        reason: String? = null,
    ): RecognitionResult {
        val sent = leadIn?.let {
            Phrase(
                startMs = phrase.startMs - it.durationMs,
                endMs = phrase.endMs,
                voicedStartMs = phrase.voicedStartMs,
                voicedEndMs = phrase.voicedEndMs,
                samples = it.samples + phrase.samples,
            )
        } ?: phrase
        val started = clock()
        var result = gate.withModel { recognizer.recognize(sent, padMs) }
        var attempt = 0
        while (result.transient && attempt < MAX_TRANSIENT_RETRIES) {
            attempt++
            log.w("Model busy (${result.error}); retry $attempt in ${attempt}s with a new recognizer")
            delay(1_000L * attempt)
            recognizer.reset()
            result = gate.withModel { recognizer.recognize(sent, padMs) }
        }
        val elapsed = clock() - started
        phrases++
        log.i(
            "Phrase #$phrases$label ${phrase.startMs}-${phrase.endMs} ms " +
                "(voiced ${phrase.voicedStartMs}-${phrase.voicedEndMs}), " +
                "recognized in $elapsed ms for ${sent.endMs - sent.startMs} ms audio: " +
                (result.error?.let { "ERROR $it" } ?: "\"${result.text}\"") +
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
        return if (leadIn == null) result else withoutLeadIn(phrase, result, leadIn, reason)
    }

    /**
     * Drops the words [result] recognized for [leadIn], by text and by timing ([LeadInOverlap]),
     * logging what was dropped and kept.
     */
    private fun withoutLeadIn(
        phrase: Phrase,
        result: RecognitionResult,
        leadIn: LeadIn,
        reason: String?,
    ): RecognitionResult {
        val timed = LeadInTiming.wordsBefore(
            result.progress,
            result.processingMs,
            phrase.startMs - result.padMs - leadIn.durationMs,
            phrase.endMs + result.padMs,
            phrase.startMs,
            onsets.lagMs,
        )
        val overlap = LeadInOverlap.strip(WordTimingEstimator.tokenize(result.text), leadIn.tokens, timed)
        if (result.error == null) {
            val known = leadIn.tokens.joinToString(" ")
            log.i(
                "  lead-in ${leadIn.durationMs} ms before ${phrase.startMs} ms" +
                    (reason?.let { " ($it)" } ?: "") + ": raw \"${result.text}\", " +
                    "stripped ${overlap.dropped.size} words \"${overlap.dropped.joinToString(" ")}\", " +
                    "kept ${overlap.kept.size} words \"${overlap.kept.joinToString(" ")}\"" +
                    when (overlap.match) {
                        OverlapMatch.MATCHED -> ""
                        OverlapMatch.NOTHING_KNOWN -> " (no known words before it)"
                        OverlapMatch.NOT_FOUND -> " (no overlap with \"$known\", kept all)"
                        OverlapMatch.UNCERTAIN -> " (uncertain overlap with \"$known\", kept all)"
                    } +
                    (overlap.timed?.let { " [timing: $it words in the lead-in]" } ?: " [no timing]") +
                    if (overlap.disagree) " (text and timing disagree: text ${overlap.textDropped})" else "",
            )
        }
        return RecognitionResult(
            text = overlap.kept.joinToString(" "),
            error = result.error,
            responses = result.responses,
            progress = LeadInOverlap.withoutDropped(result.progress, overlap.dropped.size),
            processingMs = result.processingMs,
            padMs = result.padMs,
            salvaged = result.salvaged,
            leadInMs = leadIn.durationMs,
            tailMs = result.tailMs,
        )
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
        val audioStartMs = result.audioStartMs(phrase)
        val audioEndMs = result.audioEndMs(phrase)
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
        } else if (result.leadInMs == 0L) {
            WordTimingEstimator.firstWordFromProgress(result.progress, result.processingMs, audioStartMs, audioEndMs)
                ?.let { onsets.learn(it.coerceIn(phrase.startMs, phrase.endMs), phrase.voicedStartMs) }
        }
        return estimate.words
    }

    companion object {
        const val RETRY_PAD_MS = 400L

        /** Audio sent ahead of a piece in a lead-in retry. */
        const val LEAD_IN_MS = 3_000L

        /** Voiced audio a head or remainder retry needs to be worth a recognition. */
        const val MIN_RECOVERY_MS = 1_000L

        /** Known words kept per this much lead-in: a fast speaker's rate, so the lead-in's words all fit. */
        private const val MS_PER_KNOWN_TOKEN = 200L

        const val MAX_CONSECUTIVE_ERRORS = 3
        const val MAX_TRANSIENT_RETRIES = 5
    }
}
