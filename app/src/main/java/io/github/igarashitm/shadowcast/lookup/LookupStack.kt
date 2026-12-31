package io.github.igarashitm.shadowcast.lookup

import io.github.igarashitm.shadowcast.dictionary.DictionaryPackInfo
import io.github.igarashitm.shadowcast.transcript.WordSelection

sealed interface LookupStatus {
    /** Waiting for the dictionary, a translation or a model to start answering. */
    data object Loading : LookupStatus
    data object DownloadingModel : LookupStatus
    data class DownloadingTranslation(val language: LookupLanguage) : LookupStatus

    /** The answer so far, as cards ([AnswerSection]); [lines] numbers their lines across them. */
    data class Answer(val sections: List<AnswerSection>, val done: Boolean) : LookupStatus {
        val lines: List<AnswerLine> get() = sections.lines
    }
    data class Unavailable(val message: LookupMessage) : LookupStatus

    /** No dictionary entry and no model for [expression] ([LookupUpdate.NoEntry]); [translation] may follow. */
    data class NoEntry(
        val expression: String,
        val multiWord: Boolean,
        val translation: List<AnswerLine>,
        val translatedBy: LookupSource? = null,
    ) : LookupStatus
}

/**
 * One lookup in the sheet: what was asked and how far the answer has come. [limited] is why Gemini
 * Nano isn't the one answering, if it isn't (the sheet's "Limited" indicator), and [missingPack]
 * the dictionary pack that would explain it, when it isn't installed. [handedOff] once its answer
 * was stopped for Gemini (#89): nothing the stopped lookup sends later changes it.
 */
data class LookupCard(
    val request: LookupRequest,
    val status: LookupStatus,
    val limited: LookupMessage? = null,
    val missingPack: DictionaryPackInfo? = null,
    val handedOff: Boolean = false,
) {
    /** The answer's lines, once complete; only those can be selected from. */
    val doneLines: List<AnswerLine>?
        get() = when (status) {
            is LookupStatus.Answer -> status.lines.takeIf { status.done }
            is LookupStatus.NoEntry -> status.translation
            else -> null
        }
}

/** Words selected in line [line] of the top card's answer; [words] indexes that line's [AnswerLine.words]. */
data class AnswerSelection(val line: Int, val words: WordSelection)

/**
 * The lookup sheet's cards: the first from the transcript, each further one looked up from words
 * selected in the card below it. Only the top card is shown; [trail] names them all for jumping
 * back. At most [MAX_DEPTH] cards are kept, dropping the oldest, which bounds memory without
 * getting in the way of normal use.
 */
data class LookupStack(val cards: List<LookupCard>, val selection: AnswerSelection? = null) {
    init {
        require(cards.isNotEmpty()) { "A lookup stack has at least one card" }
    }

    val top: LookupCard get() = cards.last()

    val trail: List<String> get() = cards.map { it.request.expression }

    val canGoBack: Boolean get() = cards.size > 1

    fun push(card: LookupCard): LookupStack = LookupStack((cards + card).takeLast(MAX_DEPTH))

    /** The stack without its top card, or null when only the first one is left. */
    fun back(): LookupStack? = if (canGoBack) LookupStack(cards.dropLast(1)) else null

    /** Back to the card at [index] in [trail]. */
    fun backTo(index: Int): LookupStack = LookupStack(cards.take(index.coerceIn(0, cards.lastIndex) + 1))

    /** Replaces the top card's [old] request with [new], the same lookup with more detail, when it is still on top. */
    fun withRequest(old: LookupRequest, new: LookupRequest): LookupStack =
        if (top.request == old) copy(cards = cards.dropLast(1) + top.copy(request = new)) else this

    /** Whether the top card still takes updates for [request]: not one left behind, nor one handed to Gemini. */
    private fun answering(request: LookupRequest) = top.request == request && !top.handedOff

    /** Replaces the top card's status when it still answers [request]; a late update for a card left behind is dropped. */
    fun withStatus(request: LookupRequest, status: LookupStatus): LookupStack =
        if (answering(request)) copy(cards = cards.dropLast(1) + top.copy(status = keepSwitched(status))) else this

    /**
     * The top card once its unfinished answer was stopped for Gemini (#89): the 📖 dictionary stays,
     * and each other section (or, with none yet, an explanation section) says "Asked Gemini" instead
     * of a half answer. A finished card stays as it is. Either way it takes no more updates.
     */
    fun handOff(): LookupStack {
        val status = when (val status = top.status) {
            LookupStatus.Loading, is LookupStatus.DownloadingTranslation -> LookupStatus.Answer(
                listOf(asked()),
                done = true,
            )

            is LookupStatus.Answer -> if (status.done) {
                status
            } else {
                val kept = status.sections.map { section ->
                    when (section) {
                        is AnswerSection.Dictionary -> section

                        is AnswerSection.Explanation -> section.copy(
                            lines = listOf(AnswerLine.note(AnswerNote.AskedGemini)),
                        )

                        is AnswerSection.InContext -> section.copy(
                            lines = listOf(AnswerLine.note(AnswerNote.AskedGemini)),
                        )

                        is AnswerSection.Sentence -> section.copy(
                            lines = listOf(AnswerLine.note(AnswerNote.AskedGemini)),
                        )

                        is AnswerSection.Translation -> section.copy(
                            lines = listOf(AnswerLine.note(AnswerNote.AskedGemini)),
                        )
                    }
                }
                LookupStatus.Answer(
                    if (kept.all { it is AnswerSection.Dictionary }) kept + asked() else kept,
                    done = true,
                )
            }

            else -> status
        }
        return copy(cards = cards.dropLast(1) + top.copy(status = status, handedOff = true), selection = null)
    }

    private fun asked() = AnswerSection.Explanation(LookupSource.Other, listOf(AnswerLine.note(AnswerNote.AskedGemini)))

    /**
     * The top card for [request] with its 📖 section replaced by [dictionary], another word or phrase
     * of the selection (#87); the rest of the card, the model's answer included, stays as it is.
     * A selection in the card's answer is cleared, as its lines have moved.
     */
    fun withDictionary(request: LookupRequest, dictionary: AnswerSection.Dictionary): LookupStack {
        if (top.request != request) return this
        val status = top.status as? LookupStatus.Answer ?: return this
        val sections = status.sections.map { if (it is AnswerSection.Dictionary) dictionary else it }
        return copy(cards = cards.dropLast(1) + top.copy(status = status.copy(sections = sections)), selection = null)
    }

    /** [status] with the 📖 section the user switched to kept, as the lookup's later updates carry the first one. */
    private fun keepSwitched(status: LookupStatus): LookupStatus {
        val current = (top.status as? LookupStatus.Answer)?.sections
            ?.firstOrNull { it is AnswerSection.Dictionary && it.switched } ?: return status
        if (status !is LookupStatus.Answer) return status
        return status.copy(sections = status.sections.map { if (it is AnswerSection.Dictionary) current else it })
    }

    /**
     * The top card for [request] now waits for [source]'s explanation: an empty
     * [AnswerSection.Explanation] goes under what it shows so far, whose header says who is asked.
     */
    fun asking(request: LookupRequest, source: LookupSource): LookupStack {
        if (!answering(request)) return this
        val sections = when (val status = top.status) {
            LookupStatus.Loading -> emptyList()

            is LookupStatus.Answer -> status.sections.takeIf {
                !status.done && it.none { s -> s is AnswerSection.Explanation }
            } ?: return this

            else -> return this
        }
        val status = LookupStatus.Answer(sections + AnswerSection.Explanation(source, emptyList()), done = false)
        return copy(cards = cards.dropLast(1) + top.copy(status = status))
    }

    /** Marks the top card as answered without Gemini Nano, for [reason], when it still answers [request]. */
    fun withLimited(request: LookupRequest, reason: LookupMessage): LookupStack =
        if (answering(request)) copy(cards = cards.dropLast(1) + top.copy(limited = reason)) else this

    /** Starts a selection at word [word] of line [line], if that line can be looked up from. */
    fun select(line: Int, word: Int): LookupStack =
        if (selectable(line, word)) copy(selection = AnswerSelection(line, WordSelection.start(word))) else this

    /** Drags the selection to [word]; a finger moving onto another line keeps the selection where it was. */
    fun dragTo(line: Int, word: Int): LookupStack {
        val current = selection?.takeIf { it.line == line && selectable(line, word) } ?: return this
        return copy(selection = current.copy(words = current.words.dragTo(word)))
    }

    fun clearSelection(): LookupStack = copy(selection = null)

    /** The selected text, from the first selected word's start to the last one's end. */
    val selectedText: String?
        get() {
            val s = selection ?: return null
            val line = top.doneLines?.getOrNull(s.line) ?: return null
            val first = line.words[s.words.first].first
            val last = line.words[s.words.last].last
            return line.text.substring(first, last + 1).trim(*TRIM_CHARS)
        }

    /**
     * A lookup of the selected words: in the language of the line they were selected from, for the
     * expression and the answer alike, with that line as the passage and the episode as background.
     */
    fun nestedRequest(): LookupRequest? {
        val s = selection ?: return null
        val line = top.doneLines?.getOrNull(s.line) ?: return null
        val language = line.language ?: return null
        val expression = selectedText?.ifEmpty { null } ?: return null
        return LookupRequest(expression, line.text, top.request.about, source = language, answer = language)
    }

    private fun selectable(line: Int, word: Int): Boolean {
        val answer = top.doneLines?.getOrNull(line) ?: return false
        return answer.language != null && word in answer.words.indices
    }

    companion object {
        const val MAX_DEPTH = 20

        /** Punctuation trimmed from both ends of a selection, including the full-width forms used in Japanese and Chinese. */
        val TRIM_CHARS = charArrayOf(
            '.', ',', '!', '?', ';', ':', '"', '“', '”', '(', ')', '「', '」', '『', '』', '。', '、', '！', '？', '（', '）',
        )

        fun of(card: LookupCard): LookupStack = LookupStack(listOf(card))
    }
}

/** Fills in [AnswerLine.words] for every line of every section. */
fun List<AnswerSection>.sectionsWithWords(breaker: WordBreaker): List<AnswerSection> = map { section ->
    when (section) {
        is AnswerSection.Dictionary -> section.copy(lines = section.lines.withWords(breaker))
        is AnswerSection.Explanation -> section.copy(lines = section.lines.withWords(breaker))
        is AnswerSection.Translation -> section.copy(lines = section.lines.withWords(breaker))
        is AnswerSection.InContext -> section.copy(lines = section.lines.withWords(breaker))
        is AnswerSection.Sentence -> section.copy(lines = section.lines.withWords(breaker))
    }
}

/** Fills in [AnswerLine.words] for every line that can be looked up from. */
fun List<AnswerLine>.withWords(breaker: WordBreaker): List<AnswerLine> =
    map { line -> line.language?.let { line.copy(words = breaker.words(line.text, it.code)) } ?: line }

/**
 * The word at character [offset] in [words], or the nearest one when the offset falls between
 * words (on a space or punctuation), so a finger near a word still selects it. Null without words.
 */
fun wordNear(words: List<IntRange>, offset: Int): Int? {
    if (words.isEmpty()) return null
    words.indexOfFirst { offset in it }.takeIf { it >= 0 }?.let { return it }
    return words.indices.minBy { i ->
        val word = words[i]
        if (offset < word.first) word.first - offset else offset - word.last
    }
}
