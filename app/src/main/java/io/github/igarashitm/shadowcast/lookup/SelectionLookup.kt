package io.github.igarashitm.shadowcast.lookup

import io.github.igarashitm.shadowcast.feed.FeedText
import io.github.igarashitm.shadowcast.language.Words
import io.github.igarashitm.shadowcast.transcript.TranscriptSegment
import io.github.igarashitm.shadowcast.transcript.TranscriptWord

/**
 * The lookup asked for words selected in the transcript. The expression is the selected words,
 * without the punctuation around them; the context the model reads is their phrases with one
 * phrase on each side, as a selection often ends a sentence that started before it; and the
 * episode's title and the start of its description say what it's about.
 */
object SelectionLookup {
    /** How much of the episode's description goes with the lookup, enough to tell the topic. */
    const val ABOUT_CHARS = 300

    /**
     * The request for [selection] (word indexes into [words]) in an episode in [language] (a
     * code), answered in [answer]. [episode] is its title and description (HTML or text), null
     * without one. [timed] transcripts get the selection's audio clip for "As said here".
     */
    fun request(
        selection: IntRange,
        words: List<TranscriptWord>,
        segments: List<TranscriptSegment>,
        episode: Pair<String, String?>?,
        language: String,
        answer: LookupLanguage,
        timed: Boolean,
    ): LookupRequest {
        val selected = words.subList(selection.first, selection.last + 1)
        val separator = Words.separator(language)
        val expression = selected.joinToString(separator) { it.text }.trim(*LookupStack.TRIM_CHARS)
        val firstSegment = (selected.first().segmentIndex - 1).coerceAtLeast(0)
        val lastSegment = (selected.last().segmentIndex + 1).coerceAtMost(segments.lastIndex)
        val context = (firstSegment..lastSegment).joinToString(separator) { i ->
            segments[i].words.joinToString(separator) { it.text }
        }
        val about = episode?.let { (title, description) ->
            listOf(title, FeedText.plain(description).take(ABOUT_CHARS)).filter { it.isNotBlank() }
                .joinToString(": ")
        }
        return LookupRequest(
            expression,
            context,
            about,
            source = LookupLanguage.of(language),
            answer = answer,
            clip = if (timed) LookupAudio.clip(selected, segments) else null,
            wordCount = selected.size,
        )
    }
}
