package io.github.igarashitm.shadowcast.benchmark

import io.github.igarashitm.shadowcast.ai.LoadedLlm
import io.github.igarashitm.shadowcast.lookup.AnswerLanguage
import io.github.igarashitm.shadowcast.lookup.LookupAnswer
import io.github.igarashitm.shadowcast.lookup.LookupLanguage
import io.github.igarashitm.shadowcast.lookup.LookupPrompt
import io.github.igarashitm.shadowcast.lookup.SensePick
import java.util.Locale
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

/**
 * The debug LLM lookup benchmark (#43): a fixed set of lookups (sentence, expression and
 * dictionary senses, written for the test) asked of an on-device model with the app's own
 * grounded prompt ([LookupPrompt]), so models can be compared on speed and on the answers, which
 * the owner judges on the device.
 *
 * Items with an [Item.answer] language (#73) are asked as several [Question]s, one per answer path
 * ([io.github.igarashitm.shadowcast.lookup.AnswerPath]) so the owner can choose each model's:
 * explained directly in that language, the same without the sentence as context (when
 * [Item.compareContext]), an English explanation translated on the device (the app's default), and
 * an English explanation the model translates itself. The report marks words of the sentence that
 * leak into the meaning ([Item.leaks]) and leaves fields for the owner's verdict.
 */
object LlmLookupBenchmark {
    data class Item(
        val id: String,
        val language: String,
        val expression: String,
        val sentence: String,
        val senses: List<String>,
        /** The explanation's language when it isn't English (#73), e.g. "ja". */
        val answer: String? = null,
        /** Words from the sentence that don't belong in the meaning, in any language they may come back in. */
        val leaks: List<String> = emptyList(),
        /** Also ask without the sentence, to see whether it leaks into the meaning. */
        val compareContext: Boolean = false,
        /** The right one of [senses] (from 1), for the sense-pick question (#85). */
        val sense: Int? = null,
        /** The phrases before and after [sentence], for the context-size comparison. */
        val before: List<String> = emptyList(),
        val after: List<String> = emptyList(),
    ) {
        /** The set the dialog filters by: the expression's language, or "en-ja" for English explained in Japanese. */
        val group: String get() = answer?.let { "$language-$it" } ?: language
    }

    /**
     * One way of asking about [item]: explained in [explainIn] (null for English), with the sentence as
     * context or only the expression; [translated] when the model explains in English and the
     * device translates the answer, as the app does by default, or [selfTranslated] when the model
     * then translates its own English answer.
     */
    data class Question(
        val item: Item,
        val explainIn: String? = null,
        val withContext: Boolean = true,
        val translated: Boolean = false,
        val selfTranslated: Boolean = false,
        /** Asked to pick the dictionary sense that fits (#85), in English, instead of explaining. */
        val pickSense: Boolean = false,
        /** The passage around the sentence ([Context]): the comparison of context sizes. */
        val context: Context = Context.SENTENCE,
        /** How long the Meaning is asked to be ([LookupPrompt.MEANING_LENGTH] in the app). */
        val meaningLength: String = LookupPrompt.MEANING_LENGTH,
    ) {
        /** One of the context or Meaning-length comparison questions, whose report shows lengths and times. */
        val compares: Boolean get() = context != Context.SENTENCE

        /** Asked in English, the answer translated afterwards by the device or the model. */
        val inEnglish: Boolean get() = translated || selfTranslated

        val id: String = item.id + listOfNotNull(
            explainIn?.let {
                when {
                    pickSense -> "$it-sense"
                    selfTranslated -> "$it-self-translated"
                    translated -> "$it-translated"
                    else -> it
                }
            },
            "no-context".takeIf { !withContext },
            context.id,
            "meaning-${meaningLength.replace(' ', '-')}".takeIf { meaningLength != LookupPrompt.MEANING_LENGTH },
        ).joinToString("") { "/$it" }

        /** How it was asked, for the report; null for a plain English lookup. */
        val label: String? = explainIn?.let { code ->
            val language = LookupLanguage.of(code).englishName
            when {
                pickSense -> "the model picks the dictionary sense, for $language lookups"
                selfTranslated -> "English answer translated to $language by the model"
                translated -> "English answer translated to $language on the device"
                else -> "answered in $language"
            } + (if (withContext) ", ${context.label}" else ", without the sentence") +
                if (meaningLength != LookupPrompt.MEANING_LENGTH) ", Meaning in $meaningLength sentences" else ""
        } ?: context.takeIf { it != Context.SENTENCE }?.let {
            "explained in English, ${it.label}" +
                if (meaningLength != LookupPrompt.MEANING_LENGTH) ", Meaning in $meaningLength sentences" else ""
        }
    }

    /** How much of the passage around the sentence a question gives: the app gives one phrase on each side. */
    enum class Context(val id: String?, val label: String, val before: Int, val after: Int) {
        SENTENCE(null, "with the sentence", 0, 0),
        AROUND_1("context-1-1", "with one phrase before and after (as the app)", 1, 1),
        BEFORE_2("context-2-1", "with two phrases before and one after", 2, 1),
    }

    /** The passage [question] gives: its sentence, with the phrases its [Context] adds. */
    fun passage(question: Question): String {
        val item = question.item
        val context = question.context
        return (item.before.takeLast(context.before) + item.sentence + item.after.take(context.after)).joinToString(" ")
    }

    /** The questions [item] is asked as: once, or for an [Item.answer] language the variants [Question] lists. */
    fun questions(item: Item): List<Question> {
        val language = item.answer ?: return listOf(Question(item)) + comparisons(item, null)
        return listOfNotNull(
            Question(item, language),
            Question(item, language, withContext = false).takeIf { item.compareContext },
            Question(item, language, translated = true),
            Question(item, language, selfTranslated = true),
            Question(item, language, pickSense = true).takeIf { item.sense != null },
        ) + comparisons(item, language)
    }

    /**
     * The context and Meaning-length comparison for [item] (#73): the app's context (one phrase each
     * side), two phrases before, and the app's context with a Meaning of one to three sentences;
     * explained as the app does, the model translating its own answer for another [language].
     */
    private fun comparisons(item: Item, language: String?): List<Question> {
        if (item.before.isEmpty() && item.after.isEmpty()) return emptyList()
        val self = language != null
        return listOf(
            Question(item, language, selfTranslated = self, context = Context.AROUND_1),
            Question(item, language, selfTranslated = self, context = Context.BEFORE_2),
            Question(item, language, selfTranslated = self, context = Context.AROUND_1, meaningLength = "one to three"),
        )
    }

    /** Where the set is: `app/src/test/resources/llm-benchmark`, bundled in debug builds' assets. */
    const val ASSET = "llm-lookups.json"

    /** The set in [ASSET]. */
    fun parse(json: String): List<Item> {
        val array = JSONObject(json).getJSONArray("lookups")
        return (0 until array.length()).map { i ->
            val o = array.getJSONObject(i)
            val senses = o.getJSONArray("senses")
            val leaks = o.optJSONArray("leaks")
            Item(
                o.getString("id"),
                o.getString("language"),
                o.getString("expression"),
                o.getString("sentence"),
                (0 until senses.length()).map { senses.getString(it) },
                o.optString("answer").ifEmpty { null },
                leaks?.let { array -> (0 until array.length()).map { array.getString(it) } }.orEmpty(),
                o.optBoolean("compareContext"),
                o.optInt("sense").takeIf { it > 0 },
                strings(o, "before"),
                strings(o, "after"),
            )
        }
    }

    /** The prompt the app would send for [item]: the shared grounded lookup prompt. */
    fun prompt(item: Item): String = prompt(Question(item))

    /**
     * The prompt for [question]: without context the passage is the expression alone; a translated
     * question asks for English, which the device then translates.
     */
    fun prompt(question: Question): String {
        val item = question.item
        if (question.pickSense) {
            return SensePick.prompt(item.expression, item.sentence, LookupLanguage.of(item.language), numbered(item))
        }
        return LookupPrompt.build(
            item.expression,
            if (question.withContext) passage(question) else item.expression,
            answerIn = question.explainIn.takeIf { !question.inEnglish }?.let { LookupLanguage.of(it).englishName },
            source = LookupLanguage.of(item.language),
            senses = item.senses,
            withExample = (question.explainIn ?: "en") == item.language,
            meaningLength = question.meaningLength,
        )
    }

    private fun strings(o: JSONObject, key: String): List<String> =
        o.optJSONArray(key)?.let { array -> (0 until array.length()).map { array.getString(it) } }.orEmpty()

    /** A comparison question's lengths and times (#73): what the owner weighs quality against. */
    private fun StringBuilder.appendComparison(answer: Answer) {
        val passage = passage(answer.question)
        val cut = if (passage.length >
            LookupPrompt.MAX_CONTEXT
        ) {
            " (the passage, ${passage.length} chars, is cut by the cap)"
        } else {
            ""
        }
        appendLine("   Prompt ${prompt(answer.question).length} chars$cut")
        val english = meaning(answer.english ?: answer.text)
        append("   Meaning ${english.length} chars, ${sentences(english)} sentences")
        if (answer.english != null) {
            val translated = meaning(answer.text)
            append("; translated ${translated.length} chars, ${sentences(translated)} sentences")
        }
        appendLine()
        val translation = answer.translationMs?.let { ms ->
            " + translation ${answer.translationTokens} tokens in $ms ms"
        }.orEmpty()
        val total = (answer.totalMs ?: 0) + (answer.translationMs ?: 0)
        appendLine(
            "   Output ${answer.tokens} tokens$translation; first token ${answer.firstTokenMs ?: "-"} ms; total $total ms",
        )
    }

    /** The Meaning field of an answer, in any label language. */
    private fun meaning(text: String): String =
        LookupAnswer.parse(text).firstOrNull { it.label == "Meaning" }?.value.orEmpty()

    private fun sentences(text: String): Int = text.split(Regex("[.!?。！？]+")).count { it.isNotBlank() }

    /**
     * [english], an answer in the prompt's format, as the device translation shows it in [target]:
     * each field translated with its label in [target], and the example kept with its translation
     * after it.
     */
    suspend fun translateAnswer(english: String, target: String, translate: suspend (String) -> String): String {
        val labels = LookupLanguage.of(target).labels.orEmpty()
        return english.trim().lines().filter { it.isNotBlank() }.map { line ->
            val field = FIELD.matchEntire(line.trim())
            if (field == null) {
                translate(line)
            } else {
                val (label, value) = field.destructured
                val translated = translate(value)
                "${labels[label] ?: label}：" + if (label == EXAMPLE) "$value（$translated）" else translated
            }
        }.joinToString("\n")
    }

    /** [item]'s senses as the sense-pick question numbers them. */
    private fun numbered(item: Item) = item.senses.mapIndexed { i, gloss -> SensePick.Numbered(i + 1, 0, i, gloss) }

    /** Whether a sense-pick [answer] chose its item's right sense; null for other questions. */
    fun pickedRight(answer: Answer): Boolean? {
        val expected = answer.item.sense?.takeIf { answer.question.pickSense } ?: return null
        return (SensePick.parse(answer.text, answer.item.senses.size) as? SensePick.Choice.Sense)?.number == expected
    }

    /** The words of [answer]'s item that leak into the meaning: anything before the example. */
    fun leaks(answer: Answer): List<String> {
        val meaning = meaning(answer)
        return answer.item.leaks.filter { meaning.contains(it, ignoreCase = true) }
    }

    /**
     * Whether [answer]'s meaning is in the language it was asked in, where that can be told from the
     * script: Japanese has kana (a small model asked for Japanese may answer in Chinese or English).
     * Null when it can't be told or nothing was asked.
     */
    fun inAskedLanguage(answer: Answer): Boolean? = answer.question.explainIn?.takeIf {
        !answer.question.pickSense
    }?.let { AnswerLanguage.byScript(meaning(answer), it) }

    private fun meaning(answer: Answer): String {
        val example = LookupLanguage.ALL.mapNotNull { it.labels?.get(EXAMPLE) } + EXAMPLE
        return answer.text.lines().takeWhile { line -> example.none { line.trim().startsWith(it) } }
            .joinToString("\n")
    }

    private const val EXAMPLE = "Example"
    private val FIELD = Regex("(Meaning|Nuance|Example):\\s*(.*)")

    /**
     * One answer: how long until the first piece, how many pieces in how long, and the text. Pieces
     * are tokens where the model streams one per token ([countsTokens]); Gemini Nano's Prompt API
     * streams chunks without token counts, so its speed is in characters per second instead.
     */
    data class Answer(
        val item: Item,
        val firstTokenMs: Long?,
        val tokens: Int,
        val generationMs: Long,
        val text: String,
        val error: String? = null,
        val countsTokens: Boolean = true,
        val question: Question = Question(item),
        /** The model's English answer, when [text] is its translation. */
        val english: String? = null,
        /** How long the translation took (the device's or, for a self-translated question, the model's), when there was one. */
        val translationMs: Long? = null,
        /** The pieces the model's own translation streamed, for a self-translated question. */
        val translationTokens: Int = 0,
    ) {
        val tokensPerSecond: Double? get() = if (countsTokens && generationMs > 0 &&
            tokens > 1
        ) {
            (tokens - 1) * 1000.0 / generationMs
        } else {
            null
        }

        /** Characters per second after the first piece, for models without token counts. */
        val charsPerSecond: Double?
            get() = if (!countsTokens && generationMs > 0 &&
                text.isNotEmpty()
            ) {
                text.length * 1000.0 / generationMs
            } else {
                null
            }

        /** From the question to the last piece. */
        val totalMs: Long? get() = firstTokenMs?.plus(generationMs)

        /** The speed as the report shows it: "12.3 tokens/s" or "180.0 chars/s". */
        val speed: String
            get() = tokensPerSecond?.let { "${fmt(it)} tokens/s" } ?: charsPerSecond?.let { "${fmt(it)} chars/s" }
                ?: "-"
    }

    /**
     * Asks [llm] about [item] and times it: until the first streamed piece, then the rest. Pieces
     * count as tokens (LiteRT-LM streams about one per decoded token).
     */
    suspend fun ask(
        llm: LoadedLlm,
        item: Item,
        countsTokens: Boolean = true,
        now: () -> Long = System::currentTimeMillis,
    ): Answer = ask(llm, Question(item), countsTokens, null, now)

    /**
     * Asks [question]; a translated one is then translated with [translate] (from English to its
     * language), timed separately, or fails when there is no translator.
     */
    suspend fun ask(
        llm: LoadedLlm,
        question: Question,
        countsTokens: Boolean = true,
        translate: (suspend (String, String) -> String)? = null,
        now: () -> Long = System::currentTimeMillis,
    ): Answer {
        val item = question.item
        val started = now()
        var first: Long? = null
        var pieces = 0
        val text = StringBuilder()
        val error = try {
            llm.answer(prompt(question)).collect { piece ->
                if (first == null) first = now()
                pieces++
                text.append(piece)
            }
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.message ?: e.javaClass.simpleName
        }
        val end = now()
        val firstAt = first
        val answer = Answer(
            item,
            firstAt?.minus(started),
            pieces,
            firstAt?.let { end - it } ?: 0,
            text.toString(),
            error,
            countsTokens,
            question,
        )
        val target = question.explainIn
        if (!question.inEnglish || target == null || error != null || answer.text.isBlank()) return answer
        if (question.selfTranslated) return selfTranslate(llm, answer, target, now)
        if (translate == null) return answer.copy(error = "No device translation here")
        val translationStarted = now()
        return try {
            val translated = translateAnswer(answer.text, target) { translate(it, target) }
            answer.copy(text = translated, english = answer.text, translationMs = now() - translationStarted)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            answer.copy(english = answer.text, error = "Translation failed: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    /**
     * [english], the model's answer, translated by the same model as the app's
     * [io.github.igarashitm.shadowcast.lookup.AnswerPath.ENGLISH_SELF] asks it, timed on its own.
     */
    private suspend fun selfTranslate(llm: LoadedLlm, english: Answer, target: String, now: () -> Long): Answer {
        val item = english.item
        val fields = LookupPrompt.answerFields(english.text)
            ?: return english.copy(english = english.text, error = "No fields to translate")
        val started = now()
        val text = StringBuilder()
        return try {
            val prompt = LookupPrompt.translation(
                item.expression,
                fields,
                LookupLanguage.of(target),
                LookupLanguage.of(item.language),
            )
            var tokens = 0
            llm.answer(prompt).collect {
                tokens++
                text.append(it)
            }
            english.copy(
                text = text.toString(),
                english = english.text,
                translationMs = now() - started,
                translationTokens = tokens,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            english.copy(english = english.text, error = "Translation failed: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    data class Run(
        val model: String,
        val runtime: String,
        val loadMs: Long?,
        val peakRssBytes: Long?,
        val answers: List<Answer>,
        val error: String? = null,
    )

    fun format(run: Run, device: String): String = buildString {
        appendLine("LLM lookup benchmark: ${run.model} (${run.runtime})")
        appendLine(device)
        appendLine(summary(run))
        verdict(run)?.let(::appendLine)
        for (answer in run.answers) {
            appendLine()
            appendLine(
                "== ${answer.question.id} \"${answer.item.expression}\": " +
                    "first token ${answer.firstTokenMs ?: "-"} ms, ${answer.tokens} ${if (answer.countsTokens) "tokens" else "chunks"}, ${answer.speed}",
            )
            answer.question.label?.let { appendLine("   ($it)") }
            appendLine("   ${answer.item.sentence}")
            appendAnswer(answer)
        }
    }

    /** An answer's text, its English original and translation time, the leaked words and the fields to judge. */
    private fun StringBuilder.appendAnswer(answer: Answer) {
        answer.error?.let { appendLine("   Failed: $it") }
        appendLine(answer.text.trim().ifEmpty { "(no answer)" }.prependIndent("   "))
        answer.english?.let {
            val by = if (answer.question.selfTranslated) "by the model" else "on the device"
            appendLine("   Translated $by in ${answer.translationMs ?: "-"} ms from:")
            appendLine(it.trim().prependIndent("     "))
        }
        if (answer.item.leaks.isNotEmpty() && answer.text.isNotBlank()) {
            appendLine("   Sentence words in the meaning: ${leaks(answer).joinToString().ifEmpty { "none" }}")
        }
        if (answer.text.isNotBlank() && inAskedLanguage(answer) == false) {
            appendLine(
                "   Not in ${LookupLanguage.of(
                    answer.question.explainIn.orEmpty(),
                ).englishName}: the meaning has no kana",
            )
        }
        if (answer.question.compares && answer.error == null) appendComparison(answer)
        if (answer.question.pickSense) {
            val expected = answer.item.sense
            val picked = when (val choice = SensePick.parse(answer.text, answer.item.senses.size)) {
                is SensePick.Choice.Sense -> "sense ${choice.number}"
                SensePick.Choice.None -> "none"
                SensePick.Choice.Unreadable -> "no readable answer"
            }
            appendLine(
                "   Picked $picked, expected sense $expected: ${if (pickedRight(answer) == true) "right" else "wrong"}",
            )
        } else if (answer.question.explainIn != null) {
            appendLine("   Judge: meaning [ ] right · example [ ] keeps the meaning · language [ ] natural")
        }
    }

    /** The owner's verdict line for a run with explanations in another language. */
    private fun verdict(run: Run): String? = run.answers.firstNotNullOfOrNull { it.question.explainIn }?.let {
        "Verdict for ${LookupLanguage.of(it).englishName} explanations: [ ] usable · [ ] borderline · [ ] not usable"
    }

    /**
     * Several models' runs over the same lookups (#73): each model's summary, then every lookup
     * with each model's timing and answer one after another, so the answers can be judged side by
     * side. A single run reads as [format].
     */
    fun formatComparison(runs: List<Run>, device: String): String {
        if (runs.size == 1) return format(runs.single(), device)
        return buildString {
            appendLine("LLM lookup benchmark: ${runs.joinToString(" vs ") { it.model }}")
            appendLine(device)
            for (run in runs) {
                appendLine("${run.model} (${run.runtime}): ${summary(run)}")
                verdict(run)?.let { appendLine("   $it") }
            }
            val questions = runs.flatMap { run -> run.answers.map { it.question } }.distinctBy { it.id }
            for (question in questions) {
                val item = question.item
                appendLine()
                appendLine("== ${question.id} \"${item.expression}\"")
                question.label?.let { appendLine("   ($it)") }
                appendLine("   ${item.sentence}")
                for (run in runs) {
                    val answer = run.answers.firstOrNull { it.question.id == question.id }
                    if (answer == null) {
                        appendLine("-- ${run.model}: not run" + (run.error?.let { " ($it)" } ?: ""))
                        continue
                    }
                    appendLine(
                        "-- ${run.model}: first token ${answer.firstTokenMs ?: "-"} ms, " +
                            "total ${answer.totalMs ?: "-"} ms, ${answer.speed}",
                    )
                    appendAnswer(answer)
                }
            }
        }
    }

    private fun summary(run: Run): String = buildString {
        run.error?.let { append("Failed: $it · ") }
        val done = run.answers.filter { it.error == null }
        val firstTokens = done.mapNotNull { it.firstTokenMs }.sorted()
        val totals = done.mapNotNull { it.totalMs }.sorted()
        val tokens = done.mapNotNull { it.tokensPerSecond }.sorted()
        val chars = done.mapNotNull { it.charsPerSecond }.sorted()
        val speed = median(tokens)?.let { "${fmt(it)} tokens/s" } ?: median(chars)?.let { "${fmt(it)} chars/s" } ?: "-"
        append(
            "load ${run.loadMs?.let { "$it ms" } ?: "-"} · first token median " +
                "${median(firstTokens)?.let {
                    "$it ms"
                } ?: "-"} · total median ${median(totals)?.let { "$it ms" } ?: "-"} · " +
                "generation median $speed · peak RSS " +
                (run.peakRssBytes?.let { "${it / (1024 * 1024)} MB" } ?: "-") +
                " · ${done.size} of ${run.answers.size} answered",
        )
        val picks = done.mapNotNull { pickedRight(it) }
        if (picks.isNotEmpty()) append(" · senses picked right ${picks.count { it }} of ${picks.size}")
    }

    private fun <T : Comparable<T>> median(sorted: List<T>): T? = sorted.getOrNull(sorted.size / 2)

    private fun fmt(v: Double) = String.format(Locale.US, "%.1f", v)
}
