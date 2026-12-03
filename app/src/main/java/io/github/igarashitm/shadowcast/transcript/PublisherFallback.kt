package io.github.igarashitm.shadowcast.transcript

import io.github.igarashitm.shadowcast.language.Sentences
import io.github.igarashitm.shadowcast.language.Words

/**
 * What the player shows for a publisher transcript that the device didn't line up with the audio
 * (#56 for timed transcripts, #57 for untimed ones, #75).
 *
 * Lining up needs on-device recognition. Where there's none (no ML Kit recognizer and no Parakeet
 * model, e.g. an emulator or a device without the speech feature), that's not a failure to report:
 * the transcript is still useful. A timed one keeps the publisher's timings, which are right
 * unless the host inserted ads; an untimed one is shown as text, without highlighting or jumping
 * to words. Only where recognition ran and didn't match is it a failure, with the advice to
 * transcribe on the device, which can work there.
 */
object PublisherFallback {
    enum class Outcome {
        /** Recognition ran and lined it up; nothing to fall back to. */
        LINED_UP,

        /** Timed, no recognizer: the publisher's timings as they are, with a quiet note. */
        PUBLISHER_TIMINGS,

        /** Untimed, no recognizer: the text, no highlighting or jumping, with a quiet note. */
        TEXT_ONLY,

        /** Recognition ran and couldn't line it up: an error, with the advice to transcribe on the device. */
        FAILED,
    }

    fun decide(timed: Boolean, recognizerAvailable: Boolean, failed: Boolean): Outcome = when {
        !recognizerAvailable -> if (timed) Outcome.PUBLISHER_TIMINGS else Outcome.TEXT_ONLY
        failed -> Outcome.FAILED
        else -> Outcome.LINED_UP
    }

    /** Errors that mean nothing on this device recognizes speech in the language, as opposed to recognition failing. */
    fun meansNoRecognizer(error: TranscriptionError): Boolean =
        error is TranscriptionError.RecognizerUnavailable || error is TranscriptionError.NoEngine

    /**
     * An untimed transcript's [paragraphs] as segments for reading, one per sentence with the
     * paragraph's speaker. Every time is 0: they say nothing about the audio, so the player
     * neither highlights nor seeks with them ([Outcome.TEXT_ONLY]).
     */
    fun textOnly(paragraphs: List<TranscriptParagraph>, language: String): List<TranscriptSegment> {
        val segments = ArrayList<TranscriptSegment>()
        var wordIndex = 0
        for (paragraph in paragraphs) {
            var sentence = ArrayList<String>()
            var depth = 0
            fun close() {
                if (sentence.isEmpty()) return
                val index = segments.size
                val words = sentence.map { TranscriptWord(wordIndex++, it, 0L, index) }
                segments += TranscriptSegment(index, 0L, 0L, words, paragraph.speaker)
                sentence = ArrayList()
            }
            for (word in Words.split(paragraph.text, language)) {
                sentence += word
                depth = Sentences.depthAfter(depth, word)
                if (Sentences.ends(word, depth)) close()
            }
            close()
        }
        return segments
    }
}
