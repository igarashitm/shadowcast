package io.github.igarashitm.shadowcast.benchmark

import io.github.igarashitm.shadowcast.ai.LoadedLlm
import io.github.igarashitm.shadowcast.lookup.LookupLanguage
import io.github.igarashitm.shadowcast.lookup.LookupPrompt
import java.util.Locale
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

/**
 * The debug LLM lookup benchmark (#43): a fixed set of lookups (sentence, expression and
 * dictionary senses, written for the test) asked of an on-device model with the app's own
 * grounded prompt ([LookupPrompt]), so models can be compared on speed and on the answers, which
 * the owner judges on the device.
 */
object LlmLookupBenchmark {
    data class Item(
        val id: String,
        val language: String,
        val expression: String,
        val sentence: String,
        val senses: List<String>,
    )

    /** Where the set is: `app/src/test/resources/llm-benchmark`, bundled in debug builds' assets. */
    const val ASSET = "llm-lookups.json"

    /** The set in [ASSET]. */
    fun parse(json: String): List<Item> {
        val array = JSONObject(json).getJSONArray("lookups")
        return (0 until array.length()).map { i ->
            val o = array.getJSONObject(i)
            val senses = o.getJSONArray("senses")
            Item(
                o.getString("id"),
                o.getString("language"),
                o.getString("expression"),
                o.getString("sentence"),
                (0 until senses.length()).map { senses.getString(it) },
            )
        }
    }

    /** The prompt the app would send for [item]: the shared grounded lookup prompt. */
    fun prompt(item: Item): String = LookupPrompt.build(
        item.expression,
        item.sentence,
        source = LookupLanguage.of(item.language),
        senses = item.senses,
    )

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
    ): Answer {
        val started = now()
        var first: Long? = null
        var pieces = 0
        val text = StringBuilder()
        val error = try {
            llm.answer(prompt(item)).collect { piece ->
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
        return Answer(
            item,
            firstAt?.minus(started),
            pieces,
            firstAt?.let { end - it } ?: 0,
            text.toString(),
            error,
            countsTokens,
        )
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
        for (answer in run.answers) {
            appendLine()
            appendLine(
                "== ${answer.item.id} \"${answer.item.expression}\": first token ${answer.firstTokenMs ?: "-"} ms, " +
                    "${answer.tokens} ${if (answer.countsTokens) "tokens" else "chunks"}, ${answer.speed}",
            )
            appendLine("   ${answer.item.sentence}")
            answer.error?.let { appendLine("   Failed: $it") }
            appendLine(answer.text.trim().ifEmpty { "(no answer)" }.prependIndent("   "))
        }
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
            for (run in runs) appendLine("${run.model} (${run.runtime}): ${summary(run)}")
            val items = runs.flatMap { run -> run.answers.map { it.item } }.distinctBy { it.id }
            for (item in items) {
                appendLine()
                appendLine("== ${item.id} \"${item.expression}\"")
                appendLine("   ${item.sentence}")
                for (run in runs) {
                    val answer = run.answers.firstOrNull { it.item.id == item.id }
                    if (answer == null) {
                        appendLine("-- ${run.model}: not run" + (run.error?.let { " ($it)" } ?: ""))
                        continue
                    }
                    appendLine(
                        "-- ${run.model}: first token ${answer.firstTokenMs ?: "-"} ms, " +
                            "total ${answer.totalMs ?: "-"} ms, ${answer.speed}",
                    )
                    answer.error?.let { appendLine("   Failed: $it") }
                    appendLine(answer.text.trim().ifEmpty { "(no answer)" }.prependIndent("   "))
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
    }

    private fun <T : Comparable<T>> median(sorted: List<T>): T? = sorted.getOrNull(sorted.size / 2)

    private fun fmt(v: Double) = String.format(Locale.US, "%.1f", v)
}
