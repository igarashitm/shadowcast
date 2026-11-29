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

    /** One answer: how long until the first token, how many tokens in how long, and the text. */
    data class Answer(
        val item: Item,
        val firstTokenMs: Long?,
        val tokens: Int,
        val generationMs: Long,
        val text: String,
        val error: String? = null,
    ) {
        val tokensPerSecond: Double? get() = if (generationMs > 0 &&
            tokens > 1
        ) {
            (tokens - 1) * 1000.0 / generationMs
        } else {
            null
        }
    }

    /**
     * Asks [llm] about [item] and times it: until the first streamed piece, then the rest. Pieces
     * count as tokens (LiteRT-LM streams about one per decoded token).
     */
    suspend fun ask(llm: LoadedLlm, item: Item, now: () -> Long = System::currentTimeMillis): Answer {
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
        return Answer(item, firstAt?.minus(started), pieces, firstAt?.let { end - it } ?: 0, text.toString(), error)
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
        run.error?.let { appendLine("Failed: $it") }
        val done = run.answers.filter { it.error == null }
        val firstTokens = done.mapNotNull { it.firstTokenMs }.sorted()
        val speeds = done.mapNotNull { it.tokensPerSecond }.sorted()
        appendLine(
            "load ${run.loadMs?.let {
                "$it ms"
            } ?: "-"} · first token median ${median(firstTokens)?.let { "$it ms" } ?: "-"} · " +
                "generation median ${median(speeds)?.let { fmt(it) } ?: "-"} tokens/s · peak RSS " +
                (run.peakRssBytes?.let { "${it / (1024 * 1024)} MB" } ?: "-") +
                " · ${done.size} of ${run.answers.size} answered",
        )
        for (answer in run.answers) {
            appendLine()
            appendLine(
                "== ${answer.item.id} \"${answer.item.expression}\": first token ${answer.firstTokenMs ?: "-"} ms, " +
                    "${answer.tokens} tokens, ${answer.tokensPerSecond?.let { fmt(it) } ?: "-"} tokens/s",
            )
            appendLine("   ${answer.item.sentence}")
            answer.error?.let { appendLine("   Failed: $it") }
            appendLine(answer.text.trim().ifEmpty { "(no answer)" }.prependIndent("   "))
        }
    }

    private fun <T : Comparable<T>> median(sorted: List<T>): T? = sorted.getOrNull(sorted.size / 2)

    private fun fmt(v: Double) = String.format(Locale.US, "%.1f", v)
}
