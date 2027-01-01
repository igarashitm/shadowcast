package io.github.igarashitm.shadowcast.lookup

import io.github.igarashitm.shadowcast.debug.Logger
import io.github.igarashitm.shadowcast.dictionary.DictionaryLookup
import io.github.igarashitm.shadowcast.language.LanguageFeatures
import io.github.igarashitm.shadowcast.language.WordForm
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.withContext

/**
 * What to look up: [expression], written in [source], as used in [context], explained in [answer].
 * [about] describes the episode, as background for names and topic terms.
 *
 * Lookups from the transcript go from the episode's language into the chosen lookup language; a
 * lookup of words inside an answer uses the language those words are written in for both.
 */
data class LookupRequest(
    val expression: String,
    val context: String,
    val about: String?,
    val source: LookupLanguage,
    val answer: LookupLanguage,
    /**
     * The expression's morphemes with dictionary forms and readings, for Japanese (#61): what a
     * dictionary lookup and readings in the popup need (#62). Empty for other languages.
     */
    val forms: List<WordForm> = emptyList(),
    /** The expression's reading in hiragana, for Japanese (#62): shown as 行動(こうどう). */
    val reading: String? = null,
    /** Where the selection is in the episode's audio, for "As said here" (#65); null for lookups from an answer. */
    val clip: LongRange? = null,
    /** With [clip] only estimated, what [ClipFinder] needs to find the exact one. */
    val search: ClipSearch? = null,
    /** How many transcript words were selected, to offer a standard voice for one or two (#65). */
    val wordCount: Int = 0,
    /** The selection's sentence with its neighbours ([SelectedPassage]), for LFM (#93); null for lookups from an answer. */
    val passage: String? = null,
)

/**
 * One line of an answer as shown: an optional [label] ("Meaning") and its [text], written in
 * [language], or null for the app's own notes, which aren't looked up. [words] are the character
 * ranges of the words in [text], filled in once the answer is complete ([WordBreaker]).
 *
 * A [note] line shows the app's own words instead of [text], and a [common] headword gets the word
 * "common" after it; the sheet words both in the device's language (#64). [support] is shown after
 * [text] in parentheses, muted, such as an example sentence's translation; [words] cover only
 * [text], so it isn't looked up.
 */
data class AnswerLine(
    val label: String?,
    val text: String,
    val language: LookupLanguage?,
    val words: List<IntRange> = emptyList(),
    val note: AnswerNote? = null,
    val common: Boolean = false,
    val support: String? = null,
) {
    companion object {
        fun note(note: AnswerNote): AnswerLine = AnswerLine(null, "", null, note = note)
    }
}

/**
 * One card of an answer, under a header naming where it comes from: a dictionary entry, the
 * explanation in context from a model, or a machine translation when no model answers. Lines are
 * numbered across the sections in order, for selecting words to look up further.
 */
sealed interface AnswerSection {
    val lines: List<AnswerLine>

    /**
     * An entry from the dictionary pack [pack] (its name), with the [attribution] its licence asks
     * for. A multi-word selection's card has [chips] for its words and phrases (#87), and an
     * inflected word's for its base words ("saw", "see"), [selected] showing; [switched] once the
     * user chose another than the first, so the running lookup's later updates keep it.
     */
    data class Dictionary(
        val pack: String,
        override val lines: List<AnswerLine>,
        val attribution: String,
        val chips: List<DictionaryChip> = emptyList(),
        val selected: Int = 0,
        val switched: Boolean = false,
    ) : AnswerSection

    /** The explanation in context from [source]; no [lines] yet while it is being asked. */
    data class Explanation(val source: LookupSource, override val lines: List<AnswerLine>) : AnswerSection

    /** A translation of the expression and its sentence, when no model answers. */
    data class Translation(override val lines: List<AnswerLine>) : AnswerSection

    /**
     * The dictionary sense [source] picked as the one that fits the passage (#85), shown below the
     * dictionary entry: its headword, gloss and examples as the dictionary has them. A base word's
     * sense brings its own [attribution] when the dictionary card doesn't credit its source.
     */
    data class InContext(
        val source: LookupSource,
        override val lines: List<AnswerLine>,
        val attribution: String = "",
    ) : AnswerSection
}

/** The lines of all [sections] in order, as they are numbered for selection. */
val List<AnswerSection>.lines: List<AnswerLine> get() = flatMap { it.lines }

sealed interface LookupUpdate {
    data object DownloadingModel : LookupUpdate

    /** The translation model for [language] is downloading (first use only). */
    data class DownloadingTranslation(val language: LookupLanguage) : LookupUpdate

    /** The answer so far, as [sections]; [done] once it is complete. */
    data class Answer(val sections: List<AnswerSection>, val done: Boolean) : LookupUpdate
    data class Unavailable(val reason: LookupMessage) : LookupUpdate

    /**
     * Gemini Nano isn't the one answering, for [reason] (turned off, not on this device, or
     * failing): the card says so with a small indicator and the answer comes from the dictionary, a
     * translation or the on-device model. Sent before the answer it applies to.
     */
    data class Limited(val reason: LookupMessage) : LookupUpdate

    /** [source] is being asked for the explanation now ([ExplainUpdate.Asking]). */
    data class Asking(val source: LookupSource) : LookupUpdate

    /**
     * Nothing explains [expression]: no dictionary entry, and no model answering. [multiWord]
     * selections are told to try fewer words. A machine [translation] of the expression and its
     * sentence still shows below, when there is one.
     */
    data class NoEntry(val expression: String, val multiWord: Boolean, val translation: List<AnswerLine>) :
        LookupUpdate
}

/**
 * Explains a selected expression in the answer language. Gemini Nano explains in
 * [Explainer.LANGUAGE] (told which language the expression is in), and the explanation is
 * translated on-device field by field into any other answer language, except Japanese, which it
 * answers in directly ([AnswerPath.forGemini], given to [lookUp] as `geminiPath`). Without Gemini Nano, a
 * translation of the expression and its sentence is shown instead, when the two languages differ.
 *
 * On-device models explain in English too, but translate their own answer by default ([AnswerPath];
 * some may answer in the lookup language directly, #83). Such an answer is checked and translated
 * with ML Kit only when it isn't in the lookup language ([AnswerLanguage]), Gemini Nano's too.
 *
 * English looked up in Japanese without Gemini Nano is explained by the model [JapaneseExplanation]
 * has for it, where there is one, with a prompt of its own (#93).
 */
class LookupEngine(
    private val explainer: Explainer,
    private val translator: Translator,
    private val log: Logger = Logger.debugLog("Lookup"),
    private val answerLanguage: AnswerLanguage = AnswerLanguage(),
    private val japanese: JapaneseExplanation? = null,
    private val clock: () -> Long = System::currentTimeMillis,
    private val dictionary: DictionarySource = DictionarySource { null },
) {
    /**
     * Answers [request]. A dictionary entry (#50) comes first, at once, and stays on top of the
     * card: the explanation in context (Gemini Nano's, or an on-device model's, #43) streams in
     * under it, and the entry stands in place of "unavailable" when there is none. [sensePick]
     * says which models pick a dictionary sense (#85) instead of explaining. It goes by the model that
     * answers: when Gemini Nano fails while explaining, an on-device model that takes over may pick.
     */
    fun lookUp(
        request: LookupRequest,
        geminiPath: AnswerPath = AnswerPath.ENGLISH_ML_KIT,
        sensePick: SensePickSetting = SensePickSetting.DEFAULT,
    ): Flow<LookupUpdate> = flow {
        val found = findCard(request)
        val entry = found?.let {
            val card = it.result
            listOf(
                AnswerSection.Dictionary(
                    card.pack,
                    dictionaryLines(request, card),
                    card.attribution,
                    it.chips,
                    it.selected,
                ),
            )
        }
        if (entry != null) emit(LookupUpdate.Answer(entry, done = false))
        if (explainInJapanese(request, entry)) return@flow
        if (found == null || entry == null || !offersSenses(request, found, sensePick)) {
            explain(request, found, entry, geminiPath)
            return@flow
        }
        val geminiPicks = sensePick.picks(gemini = true)
        var pick = pickSense(request, found, entry, geminiPicks)
        if (!pick.done && !geminiPicks && !pick.geminiFailed) {
            if (explain(request, found, entry, geminiPath, untilGeminiFails = true)) return@flow
            pick = pickSense(request, found, entry, geminiPicks, geminiFailed = true)
        }
        if (!pick.done) explain(request, found, entry, geminiPath, pick.geminiFailed)
    }

    /**
     * Has the model made for Japanese say what the expression means in its passage (#93), below the
     * dictionary [entry], where there is one for this lookup. False when there's none or it failed:
     * the card is back at the entry then, and the lookup goes on without it. An answer that isn't in
     * Japanese isn't shown while it's written, and is translated at the end, like any model's.
     */
    private suspend fun FlowCollector<LookupUpdate>.explainInJapanese(
        request: LookupRequest,
        entry: List<AnswerSection>?,
    ): Boolean {
        val model = japanese?.modelFor(request) ?: return false
        val source = LookupSource.OnDevice(model.modelName.orEmpty())
        val sections = { lines: List<AnswerLine> -> entry.orEmpty() + AnswerSection.Explanation(source, lines) }
        emit(LookupUpdate.Limited(LookupMessage.GeminiUnavailable))
        japanese.remembered(model, request)?.let { answer ->
            emit(LookupUpdate.Answer(sections(listOf(AnswerLine(null, answer, request.answer))), done = true))
            log.i("Showed ${model.modelName}'s answer from before")
            return true
        }
        emit(LookupUpdate.Asking(source))
        val started = clock()
        var firstMs: Long? = null
        var answer = ""
        try {
            japanese.explain(model, request).collect { text ->
                answer = text
                if (AnswerLanguage.byScript(text, request.answer.code) != false) {
                    if (firstMs == null) firstMs = clock() - started
                    emit(LookupUpdate.Answer(sections(listOf(AnswerLine(null, text, request.answer))), done = false))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            log.w("${model.modelName} couldn't explain", e)
            answer = ""
        }
        val tookMs = clock() - started
        if (answer.isEmpty()) {
            log.i("No answer from ${model.modelName} after $tookMs ms; going on without it")
            emit(LookupUpdate.Answer(entry.orEmpty(), done = false))
            return false
        }
        val asked = answerLanguage.check(answer, request.answer).matches
        val lines = if (asked) {
            japanese.remember(model, request, answer)
            listOf(AnswerLine(null, answer, request.answer))
        } else {
            val shown = ExplanationLines(request) { from -> prepareAnswer(from, request) }
            shown.askedIn(request.answer)
            shown.finished(answer) ?: listOf(AnswerLine.note(AnswerNote.NotTranslated(request.answer)))
        }
        emit(LookupUpdate.Answer(sections(lines), done = true))
        log.i(
            "Showed ${model.modelName}'s answer: ${answer.length} characters in $tookMs ms, " +
                "the first after ${firstMs ?: tookMs} ms" + if (asked) "" else "; translated",
        )
        return true
    }

    /**
     * Has a model explain the expression, grounded in the senses [found], below the [entry]. Returns
     * whether the lookup is done: with [untilGeminiFails] it isn't when Gemini Nano fails and an
     * on-device model is there to take over, which hasn't been asked yet then.
     */
    private suspend fun FlowCollector<LookupUpdate>.explain(
        request: LookupRequest,
        found: CardEntry?,
        entry: List<AnswerSection>?,
        geminiPath: AnswerPath,
        geminiFailed: Boolean = false,
        untilGeminiFails: Boolean = false,
    ): Boolean {
        val senses = found?.let { SensePick.number(it.result.hit, LookupPrompt.MAX_SENSES) }.orEmpty().map { it.text }
        var handedOver = false
        var untranslatable = false
        var explanation = ""
        var source: LookupSource = LookupSource.Other
        val shownLines = ExplanationLines(request) { from -> prepareAnswer(from, request) }

        /** Shows [update]; false ends the explanation, when Gemini Nano hands over or nothing can translate it. */
        suspend fun show(update: ExplainUpdate): Boolean {
            when (update) {
                ExplainUpdate.DownloadingModel -> emit(LookupUpdate.DownloadingModel)

                is ExplainUpdate.Limited -> {
                    handedOver = untilGeminiFails && update.reason == LookupMessage.GeminiNotResponding
                    if (handedOver) return false
                    explanation = ""
                    limited(update.reason, entry)
                }

                is ExplainUpdate.Asking -> {
                    source = update.source
                    shownLines.askedIn(update.language)
                    // Only an answer asked in another language is sure to need translating (AnswerPath).
                    untranslatable = update.language != request.answer && !prepareAnswer(update.language, request)
                    if (untranslatable) return false
                    emit(LookupUpdate.Asking(update.source))
                }

                is ExplainUpdate.Text -> {
                    explanation = update.text
                    val shown = shownLines.streamed(explanation)
                    if (shown != null) {
                        val section = AnswerSection.Explanation(source, noted(request, shown))
                        emit(LookupUpdate.Answer(entry.orEmpty() + section, done = false))
                    }
                }

                is ExplainUpdate.Unavailable -> {
                    explanation = ""
                    standIn(request, update.reason, entry, found)
                }

                ExplainUpdate.GeminiExplains -> Unit
            }
            return true
        }
        explainer.explain(
            request.expression,
            request.context,
            request.about,
            request.source,
            request.answer,
            senses,
            found?.part,
            geminiPath = geminiPath,
            geminiFailed = geminiFailed,
        ).takeWhile { show(it) }.collect()
        if (handedOver) return false
        val answer = if (untranslatable || explanation.isEmpty()) null else shownLines.finished(explanation)
        if (answer != null) {
            val section = AnswerSection.Explanation(source, noted(request, answer))
            emit(LookupUpdate.Answer(entry.orEmpty() + section, done = true))
        } else if (entry != null && (untranslatable || explanation.isNotEmpty())) {
            val note = AnswerLine.note(AnswerNote.NotTranslated(request.answer))
            emit(LookupUpdate.Answer(entry + AnswerSection.Explanation(source, listOf(note)), done = true))
        }
        return true
    }

    /**
     * Makes sure an answer to [request] written in [from] can be shown translated, with the expression
     * itself above it. When it can't, the card has been told why ([prepare]).
     */
    private suspend fun FlowCollector<LookupUpdate>.prepareAnswer(
        from: LookupLanguage,
        request: LookupRequest,
    ): Boolean = listOf(from, request.source).distinct().all { it == request.answer || prepare(it, request.answer) }

    /**
     * Says on the card that Gemini Nano isn't the one answering. After it failed, the card also goes
     * back to the dictionary [entry], or to nothing: whatever Gemini Nano wrote is dropped, and the
     * on-device model's own section takes its place.
     */
    private suspend fun FlowCollector<LookupUpdate>.limited(reason: LookupMessage, entry: List<AnswerSection>?) {
        emit(LookupUpdate.Limited(reason))
        if (reason.failure) emit(LookupUpdate.Answer(entry.orEmpty(), done = false))
    }

    /** Ends the lookup without a model, for [reason]: the dictionary [entry], a translation, or why there is neither. */
    private suspend fun FlowCollector<LookupUpdate>.standIn(
        request: LookupRequest,
        reason: LookupMessage,
        entry: List<AnswerSection>?,
        found: CardEntry?,
    ) {
        if (reason.limits) emit(LookupUpdate.Limited(reason))
        val fallback = withoutModel(request, reason, found?.result?.glosses == request.answer)
        emit(if (entry == null) noEntry(request, reason, fallback) else withEntry(fallback, entry))
    }

    /**
     * How asking for a dictionary sense went: with it, the lookup is [done], or else it explains,
     * without asking Gemini Nano again if it failed ([geminiFailed]).
     */
    private class Pick(val done: Boolean, val geminiFailed: Boolean = false)

    /**
     * Whether a model may pick the dictionary sense (#85) rather than explaining: a lookup in
     * another language than the expression's, whose entry covers it and is bilingual, already in the
     * lookup language, unless [sensePick] turns it off for every model.
     */
    private fun offersSenses(request: LookupRequest, found: CardEntry, sensePick: SensePickSetting): Boolean {
        if (request.answer == request.source || found.result.glosses != request.answer) return false
        if (found.result.hit.entries.isEmpty()) return false
        if (sensePick == SensePickSetting.OFF) {
            log.i("Sense pick turned off in Debug; explaining instead")
            return false
        }
        if (found.part != null) {
            log.i("Dictionary entry covers only \"${found.part}\"; explaining the whole selection instead")
        }
        return found.part == null
    }

    /** Whether [found] is an entry for the whole selection, not only for a word of it. */
    private fun coversSelection(request: LookupRequest, found: DictionaryResult): Boolean =
        DictionaryLookup.covers(found.hit.matched, request.expression, request.source.code, request.forms)

    /**
     * Asks the explaining model which sense of [found] fits the passage ([SensePick]), and shows it
     * below the [entry], where the explanation goes: the dictionary is the answer, the model's pick
     * supporting information. Its one-line reason goes only to the local debug log: translated, it
     * didn't make sense on the card. Not shown, after logging why, when it
     * answered "none", couldn't be read, or no model answered. When none is left to explain either,
     * a stand-in ends the lookup. Without [geminiPicks], Gemini Nano isn't asked, only an on-device
     * model in its place.
     */
    private suspend fun FlowCollector<LookupUpdate>.pickSense(
        request: LookupRequest,
        card: CardEntry,
        entry: List<AnswerSection>,
        geminiPicks: Boolean,
        geminiFailed: Boolean = false,
    ): Pick {
        val found = card.result
        val senses = SensePick.number(found.hit)
        var text = ""
        var source: LookupSource = LookupSource.Other
        var unavailable: LookupMessage? = null
        var geminiExplains = false
        var failed = geminiFailed
        explainer.explain(
            request.expression,
            request.context,
            request.about,
            request.source,
            request.answer,
            pickFrom = senses,
            geminiPicks = geminiPicks,
            geminiFailed = geminiFailed,
        ).collect {
            when (it) {
                ExplainUpdate.DownloadingModel -> emit(LookupUpdate.DownloadingModel)

                is ExplainUpdate.Limited -> {
                    text = ""
                    failed = it.reason == LookupMessage.GeminiNotResponding
                    limited(it.reason, entry)
                }

                is ExplainUpdate.Asking -> {
                    source = it.source
                    emit(LookupUpdate.Asking(it.source))
                }

                is ExplainUpdate.Text -> text = it.text

                is ExplainUpdate.Unavailable -> unavailable = it.reason

                ExplainUpdate.GeminiExplains -> geminiExplains = true
            }
        }
        if (geminiExplains) return Pick(done = false)
        unavailable?.let { reason ->
            if (reason.failure) standIn(request, reason, entry, card)
            return Pick(done = reason.failure, failed)
        }
        val choice = SensePick.parse(text, senses.size)
        if (choice !is SensePick.Choice.Sense) {
            log.i(
                "The model picked no sense (${if (choice == SensePick.Choice.None) "none" else "no readable answer"}); explaining instead",
            )
            return Pick(done = false, failed)
        }
        val picked = senses[choice.number - 1]
        log.i(
            "The model picked sense ${choice.number} of ${senses.size}" +
                (choice.reason?.let { "; reason: \"$it\"" } ?: ""),
        )
        val lines = DictionaryAnswer.chosen(found, picked.entry, picked.sense, request.source)
        val fromBase = found.hit.allEntries[picked.entry].takeIf { picked.entry >= found.hit.entries.size }
        val credit = fromBase?.let { DictionaryAnswer.attribution(listOf(it), found.attribution) }
            ?.takeIf { it !in found.attribution }.orEmpty()
        emit(LookupUpdate.Answer(entry + AnswerSection.InContext(source, lines, credit), done = true))
        return Pick(done = true)
    }

    /**
     * Without Gemini Nano (turned off, not on the device or failing) and without a dictionary entry, the
     * card says there is no entry, above the translation when one could be made. Other reasons
     * (busy, a failed download) keep their own messages, which say what to do.
     */
    private fun noEntry(request: LookupRequest, reason: LookupMessage, fallback: LookupUpdate): LookupUpdate {
        if (!reason.limits) return fallback
        val translation = when {
            fallback is LookupUpdate.Answer -> fallback.sections.lines
            fallback is LookupUpdate.Unavailable && fallback.reason == reason -> emptyList()
            else -> return fallback
        }
        log.i("No dictionary entry for \"${request.expression}\"")
        return LookupUpdate.NoEntry(request.expression, isMultiWord(request), translation)
    }

    /** More than one word: as many transcript words were selected, or the text has spaces. */
    private fun isMultiWord(request: LookupRequest): Boolean = if (request.wordCount > 0) {
        request.wordCount > 1
    } else {
        request.expression.trim().split(Regex("""\s+""")).size > 1
    }

    /** [update] with the dictionary [entry] first; an entry turns "unavailable" into an answer. */
    private fun withEntry(update: LookupUpdate, entry: List<AnswerSection>?): LookupUpdate = when {
        entry == null -> update
        update is LookupUpdate.Answer -> update.copy(sections = entry + update.sections)
        else -> LookupUpdate.Answer(entry, done = true)
    }

    /**
     * The dictionary entry as card lines in the lookup language: definitions translated when the
     * pack is in the expression's language and the lookup language differs; headword and examples
     * stay as written.
     */
    private suspend fun findEntry(request: LookupRequest): DictionaryResult? = try {
        dictionary.find(request)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        log.w("Dictionary lookup failed", e)
        null
    }

    /**
     * What the 📖 card shows first: [result], with the [chips] to switch it by, the [selected] one
     * being whose entry it is. [part] is the word or phrase of the selection it is for, or null when
     * it covers the whole selection.
     */
    private class CardEntry(
        val result: DictionaryResult,
        val chips: List<DictionaryChip>,
        val selected: Int = 0,
        val part: String? = null,
    )

    /**
     * The card for [request]'s selection: the entry that covers it, else the one of the chip
     * [DictionaryChips.first] names, found like [dictionaryCard] finds it when that chip is tapped.
     * Looked up as a whole, a selection gives whichever of its words the first pack has, not that one.
     */
    private suspend fun findCard(request: LookupRequest): CardEntry? {
        val whole = findEntry(request) ?: return null
        if (coversSelection(request, whole)) return CardEntry(whole, DictionaryChips.ofBases(whole.hit))
        val chips = chipsFor(request)
        if (chips.isEmpty()) return CardEntry(whole, DictionaryChips.ofBases(whole.hit), part = whole.hit.matched)
        val selected = DictionaryChips.first(chips) ?: return null
        val chip = chips[selected]
        val found = findEntry(chip.within(request)) ?: return null
        return if (chips.size > 1) {
            CardEntry(found, chips, selected, chip.text)
        } else {
            CardEntry(found, DictionaryChips.ofBases(found.hit), part = chip.text)
        }
    }

    /** The lookup of this chip's word or phrase alone. */
    private fun DictionaryChip.within(request: LookupRequest) = request.copy(expression = expression, forms = forms)

    /** The chips for [request]'s selection (#87), each looked up in the dictionary this lookup uses; off the main thread. */
    private suspend fun chipsFor(request: LookupRequest): List<DictionaryChip> = try {
        withContext(Dispatchers.Default) {
            DictionaryChips.of(request.expression, request.source.code, request.forms) { text, forms ->
                dictionary.find(request.copy(expression = text, forms = forms))?.hit
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        log.w("Couldn't list the selection's words for the dictionary card", e)
        emptyList()
    }

    /**
     * The 📖 card for [chip] of [request]'s selection (#87), for switching the card without asking
     * the model again: a local dictionary lookup, its definitions translated as the first card's.
     * Null when the chip has no entry.
     */
    suspend fun dictionaryCard(request: LookupRequest, chip: DictionaryChip): AnswerSection.Dictionary? {
        val part = chip.within(request)
        val found = findEntry(part) ?: return null
        return AnswerSection.Dictionary(found.pack, dictionaryLines(part, found), found.attribution)
    }

    private suspend fun dictionaryLines(request: LookupRequest, result: DictionaryResult): List<AnswerLine> {
        log.i("Dictionary: \"${result.hit.matched}\" → ${result.hit.entries.size} entries")
        val translate = result.glosses != request.answer &&
            translator.isReady(result.glosses.code, request.answer.code).let { ready ->
                ready ||
                    prepareQuietly(result.glosses, request.answer)
            }
        return DictionaryAnswer.lines(result, request.source) { gloss ->
            if (result.glosses == request.answer ||
                !translate
            ) {
                gloss
            } else {
                translate(gloss, result.glosses, request.answer)
            }
        }.map { line ->
            if (translate &&
                line.language == result.glosses
            ) {
                line.copy(language = request.answer)
            } else {
                line
            }
        }
    }

    private suspend fun prepareQuietly(source: LookupLanguage, target: LookupLanguage): Boolean = try {
        translator.download(source.code, target.code)
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        log.w("Translation models ${source.code} → ${target.code} failed to download; showing the text as written", e)
        false
    }

    /**
     * [lines] with a note in front when Gemini Nano isn't validated for the expression's language
     * ([LanguageFeatures.geminiValidated]): the explanation is still shown, but the user is told
     * to weigh it.
     */
    private fun noted(request: LookupRequest, lines: List<AnswerLine>): List<AnswerLine> =
        if (LanguageFeatures.geminiValidated(request.source.code)) {
            lines
        } else {
            listOf(AnswerLine.note(AnswerNote.NotValidated(request.source.code))) + lines
        }

    /** Makes sure [source] can be translated into [target], downloading models on first use. */
    private suspend fun FlowCollector<LookupUpdate>.prepare(source: LookupLanguage, target: LookupLanguage): Boolean {
        if (translator.isReady(source.code, target.code)) return true
        emit(LookupUpdate.DownloadingTranslation(target))
        return try {
            translator.download(source.code, target.code)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.w("Translation models ${source.code} → ${target.code} failed to download", e)
            emit(LookupUpdate.Unavailable(LookupMessage.TranslationDownloadFailed(target)))
            false
        }
    }

    /**
     * The explanation as card lines, while it streams ([streamed]) and once it's done ([finished]).
     * An answer in [Explainer.LANGUAGE] for another lookup language is translated ([Progressive]).
     * An answer asked in the lookup language (an [AnswerPath] other than English with ML Kit) waits
     * until its meaning is complete, which is
     * checked with [AnswerLanguage]: in the language, it's shown as written, with the example's
     * translation added at the end; not, it's translated from the language it seems to be in.
     * Translation models are only downloaded for that ([prepare]), and then at the end, when the
     * model and its memory are free for others. English lookups are shown as written, as before.
     */
    private inner class ExplanationLines(
        private val request: LookupRequest,
        private val prepare: suspend (LookupLanguage) -> Boolean,
    ) {
        private var asked: LookupLanguage = Explainer.LANGUAGE
        private var translating: Progressive? = null
        private var decided = false
        private val labels = HashMap<String, String>()

        fun askedIn(language: LookupLanguage) {
            asked = language
            translating = null
            decided = false
        }

        /** The lines so far, or null while there is nothing new to show. */
        suspend fun streamed(answer: String): List<AnswerLine>? {
            val text = LookupAnswer.withoutPartialLabel(answer)
            if (!decide(text, final = false)) return null
            val progressive = translating ?: return asWritten(text, final = false).takeIf { it.isNotEmpty() }
            return progressive.completed(text)
        }

        /** The complete lines, or null when the answer is in another language and can't be translated. */
        suspend fun finished(text: String): List<AnswerLine>? {
            val dropped = LookupAnswer.read(text).dropped
            if (dropped.isNotEmpty()) {
                log.i(
                    "The model repeated fields; kept the first of each, dropped ${dropped.joinToString()}",
                )
            }
            if (!decide(text, final = true)) return null
            return translating?.finished(text) ?: asWritten(text, final = true)
        }

        /**
         * Chooses between showing and translating once it can; false while the meaning is still
         * streaming or can't be translated yet, or, once [final], at all.
         */
        private suspend fun decide(text: String, final: Boolean): Boolean {
            if (decided) return true
            if (asked != request.answer) {
                translating = Progressive(request, asked)
            } else if (request.answer != Explainer.LANGUAGE) {
                val fields = LookupAnswer.parse(text)
                val meaning = fields.indexOfFirst { it.label == MEANING }.takeIf { it >= 0 } ?: 0
                if (!final && meaning >= fields.size - 1) return false
                val verdict = answerLanguage.check(fields.getOrNull(meaning)?.value.orEmpty(), request.answer)
                if (!verdict.matches) translating = fallback(verdict.language, final) ?: return false
            }
            decided = true
            return true
        }

        private suspend fun fallback(language: String?, final: Boolean): Progressive? {
            val from = LookupLanguage.ALL.firstOrNull { it.code == language } ?: Explainer.LANGUAGE
            val ready = listOf(from, request.source).all { it == request.answer || isReady(it) }
            if (!ready && !final) return null
            log.i(
                "The model answered in ${language ?: "an unknown language"}, not ${request.answer.englishName}; " +
                    "translating it from ${from.englishName}",
            )
            return if (ready || prepare(from)) Progressive(request, from) else null
        }

        private suspend fun isReady(from: LookupLanguage) = translator.isReady(from.code, request.answer.code)

        /** [text] translated into the lookup language, or null when the models can't be downloaded. */
        private suspend fun translated(text: String, from: LookupLanguage): String? =
            if (isReady(from) || prepareQuietly(from, request.answer)) translate(text, from, request.answer) else null

        private suspend fun asWritten(text: String, final: Boolean): List<AnswerLine> =
            shownFields(request, text, final).map { field ->
                val label = shownLabel(field)?.let { label(it) }
                if (field.label == EXAMPLE) {
                    val support = if (final && request.source != request.answer) {
                        translated(field.value, request.source)
                    } else {
                        null
                    }
                    AnswerLine(label, field.value, request.source, support = support)
                } else {
                    AnswerLine(label, field.value, request.answer)
                }
            }

        private suspend fun label(label: String): String {
            val answer = request.answer
            if (answer == Explainer.LANGUAGE) return label
            answer.labels?.get(label)?.let { return it }
            return labels.getOrPut(label) { translated(label, Explainer.LANGUAGE) ?: label }
        }
    }

    /**
     * A translated answer built while the explanation streams, so the card never shows the
     * untranslated text: a field is translated once it is complete, which is when the next label
     * starts ([completed]), and the last one when the stream ends ([finished]).
     */
    private inner class Progressive(private val request: LookupRequest, private val from: LookupLanguage) {
        private val lines = mutableListOf<AnswerLine>()
        private var done = 0
        private var started = false

        /** The translated lines so far, or null while no new field has completed. */
        suspend fun completed(explanation: String): List<AnswerLine>? {
            val open = LookupAnswer.parse(explanation).lastOrNull()
            val fields = shownFields(request, explanation, final = false)
            return if (translateUpTo(fields, fields.count { it != open })) lines.toList() else null
        }

        suspend fun finished(explanation: String): List<AnswerLine> {
            val fields = shownFields(request, explanation, final = true)
            translateUpTo(fields, fields.size)
            return lines.toList()
        }

        private suspend fun translateUpTo(fields: List<AnswerField>, count: Int): Boolean {
            if (count <= done) return false
            if (!started) {
                started = true
                if (request.source != request.answer) {
                    lines +=
                        AnswerLine(
                            null,
                            "「${translate(request.expression, request.source, request.answer)}」",
                            request.answer,
                        )
                }
            }
            for (field in fields.subList(done, count)) lines += translatedField(request, field, from)
            done = count
            return true
        }
    }

    /**
     * The fields of [text] the card shows. An example is asked for only when the lookup language is
     * the expression's own (the 📖 card has the dictionary's examples otherwise), so one written
     * anyway is dropped; and it shows only once complete ([final]) and only when it uses the
     * expression ([ExampleCheck]): a small model sometimes puts an explanation there instead.
     */
    private suspend fun shownFields(request: LookupRequest, text: String, final: Boolean): List<AnswerField> {
        val fields = LookupAnswer.parse(text)
        val example = fields.firstOrNull { it.label == EXAMPLE } ?: return fields
        val keep = final && request.source == request.answer && usesExpression(example.value, request)
        return if (keep) fields else fields.filter { it.label != EXAMPLE }
    }

    /** The label [field] has on the card: none for the meaning, which is what the card is about. */
    private fun shownLabel(field: AnswerField): String? = field.label.takeIf { it != MEANING }

    /** Whether [example] uses [request]'s expression in any form, irregular ones from the dictionary included; logs when not. */
    private suspend fun usesExpression(example: String, request: LookupRequest): Boolean {
        val language = request.source.code
        val words = DictionaryLookup.words(example) + DictionaryLookup.words(request.expression)
        val known = words.associate { it.lowercase() to findLemmas(it, language) }
        val uses = ExampleCheck.uses(example, request.expression, language, request.forms) { known[it].orEmpty() }
        if (!uses) log.i("Dropped an example without the expression")
        return uses
    }

    private suspend fun findLemmas(word: String, language: String): List<String> = try {
        dictionary.lemmas(word, language)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        emptyList()
    }

    /** One field of the answer translated, the example kept as written with its translation as support. */
    private suspend fun translatedField(
        request: LookupRequest,
        field: AnswerField,
        from: LookupLanguage,
    ): List<AnswerLine> {
        if (field.label == "Japanese") return emptyList()
        val answer = request.answer
        val label = shownLabel(field)?.let { answer.labels?.get(it) ?: translate(it, Explainer.LANGUAGE, answer) }
        return if (field.label == EXAMPLE) {
            val support = if (request.source != answer) translate(field.value, request.source, answer) else null
            listOf(AnswerLine(label, field.value, request.source, support = support))
        } else {
            listOf(AnswerLine(label, translate(field.value, from, answer), answer))
        }
    }

    private suspend fun translate(text: String, source: LookupLanguage, target: LookupLanguage): String =
        translator.translate(text, source.code, target.code)

    /**
     * Without Gemini Nano: a translation of the expression and its sentence into the answer
     * language. Nothing can be offered when they are in the same language (the answer always stays
     * in the chosen language): then it's unavailable for [reason], which says what to do about the
     * model. When a dictionary
     * written in the answer language has the expression ([entryInAnswer], e.g. en-ja, #82), the
     * expression's word-for-word translation ("piece of cake" → 「ケーキの片」 under 朝飯前) is left
     * out; the sentence's stays.
     */
    private suspend fun FlowCollector<LookupUpdate>.withoutModel(
        request: LookupRequest,
        reason: LookupMessage,
        entryInAnswer: Boolean,
    ): LookupUpdate {
        if (request.source == request.answer) return LookupUpdate.Unavailable(reason)
        if (!prepare(request.source, request.answer)) {
            return LookupUpdate.Unavailable(LookupMessage.TranslationDownloadFailed(request.answer))
        }
        log.i("Gemini Nano unavailable ($reason); showing a translation instead")
        val answer = request.answer
        val lines = listOfNotNull(
            if (entryInAnswer) {
                null
            } else {
                AnswerLine(
                    null,
                    "「${translate(request.expression, request.source, answer)}」",
                    answer,
                )
            },
            AnswerLine(null, translate(request.context.trim(), request.source, answer), answer),
        )
        return LookupUpdate.Answer(listOf(AnswerSection.Translation(lines)), done = true)
    }

    private companion object {
        const val EXAMPLE = "Example"
        const val MEANING = "Meaning"
    }
}
