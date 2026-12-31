package io.github.igarashitm.shadowcast.lookup

import io.github.igarashitm.shadowcast.feed.FeedText
import io.github.igarashitm.shadowcast.language.Words
import io.github.igarashitm.shadowcast.transcript.TranscriptSegment
import io.github.igarashitm.shadowcast.transcript.TranscriptWord
import io.github.igarashitm.shadowcast.transcript.WordTimes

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
     * without one. A transcript whose times are the audio's gets the selection's clip for "As said
     * here", by how it got its word [times], and with estimated ones what it takes to find the words; null for one shown as text only.
     */
    fun request(
        selection: IntRange,
        words: List<TranscriptWord>,
        segments: List<TranscriptSegment>,
        episode: Pair<String, String?>?,
        language: String,
        answer: LookupLanguage,
        times: WordTimes?,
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
            clip = times?.let { LookupAudio.clip(selected, segments, it) },
            search = if (times == WordTimes.ESTIMATED) {
                LookupAudio.search(selection, words, segments, language)
            } else {
                null
            },
            wordCount = selected.size,
            sentence = SelectedSentence.around(
                selection,
                words,
                words.indexOfFirst {
                    it.segmentIndex >= firstSegment
                }..words.indexOfLast { it.segmentIndex <= lastSegment },
            ).joinToString(separator) { words[it].text },
        )
    }
}
