package io.github.igarashitm.shadowcast.benchmark

import java.util.Locale

/**
 * The Debug translation benchmark (#88): ML Kit against two downloaded models, ElanMT-BT and
 * M2M100 418M, translating English to Japanese and back, with and without the #86 spoken
 * cleanup the app applies before translating a transcript.
 *
 * Its text is all redistributable, never podcast text: FLEURS sentences (CC BY 4.0), scored with
 * [Chrf] against the other language's reference; a hand-written spoken set ([SPOKEN_EN],
 * [SPOKEN_JA]) of fillers, quotative "like" and idioms, unscored and shown side by side for the
 * owner to judge; and the synthetic test podcast's script, also unscored.
 */
object TranslationBenchmark {
    enum class Direction(val source: String, val target: String, val label: String) {
        EN_JA("en", "ja", "en→ja"),
        JA_EN("ja", "en", "ja→en"),
    }

    enum class Engine(val label: String) {
        ML_KIT("ML Kit"),
        ELAN_MT("ElanMT-BT"),
        M2M100("M2M100 418M"),
    }

    /** An [engine], given the transcript as spoken or [cleaned] for translation (#86). */
    data class Variant(val engine: Engine, val cleaned: Boolean) {
        val label: String get() = engine.label + if (cleaned) " · cleaned" else ""
    }

    /** What the benchmark compares: the cleanup with ML Kit and ElanMT; M2M100 as a baseline only. */
    val VARIANTS = listOf(
        Variant(Engine.ML_KIT, cleaned = false),
        Variant(Engine.ML_KIT, cleaned = true),
        Variant(Engine.ELAN_MT, cleaned = false),
        Variant(Engine.ELAN_MT, cleaned = true),
        Variant(Engine.M2M100, cleaned = false),
    )

    data class Sentence(val text: String, val reference: String? = null)

    data class TestSet(val name: String, val direction: Direction, val sentences: List<Sentence>) {
        val scored: Boolean get() = sentences.any { it.reference != null }
    }

    /** FLEURS sentence counts the benchmark can run per direction; 321 sentences are in both test splits. */
    val FLEURS_COUNTS = listOf(25, 100, 321)

    /** Written to sound spoken: fillers, quotative and approximating "like", idioms, and plain "like" as a check. */
    val SPOKEN_EN = listOf(
        "It was, like, huge.",
        "It took like 20 minutes to get there.",
        "And I was like, no way, that's not happening.",
        "She was like, are you serious right now?",
        "So basically, like, nobody showed up.",
        "Uh, I think, I think we should, like, head out soon.",
        "Um, so, you know, we kind of just winged it.",
        "I like this place a lot.",
        "That exam was a piece of cake.",
        "Let's call it a day, I'm exhausted.",
        "He totally dropped the ball on that one.",
        "I mean, it's not rocket science, right?",
    )

    /** えー, あの and なんか as fillers, and あの人, その時 and その本, where they aren't. */
    val SPOKEN_JA = listOf(
        "えー、今日はですね、あの、ちょっと面白い話をします。",
        "えー、それでですね、えー、次の話題に移ります。",
        "あの、すみません、駅はどこですか？",
        "なんか、すごく疲れちゃって。",
        "えっと、まあ、そんな感じですかね。",
        "私、私はそう思わないです。",
        "あの人、昨日も来てたよね。",
        "その時、なんか変な音がしたんですよ。",
        "その本、もう読んだ？",
        "まあ、仕方ないですね。",
        "いや、それはちょっと無理かなと思って。",
        "これって、猫の手も借りたいって感じですよね。",
    )

    /**
     * Characters an hour of speech has, for projecting an episode: 150 English words a minute (six
     * characters each, with the space), 300 Japanese characters a minute.
     */
    private val CHARS_PER_HOUR = mapOf("en" to 150 * 6 * 60, "ja" to 300 * 60)

    /**
     * The sentences FLEURS has in both [english] and [japanese] (its test TSVs: id, file, text, …),
     * matched by sentence id in the Japanese file's order, each once.
     */
    fun fleursPairs(english: String, japanese: String): List<Pair<String, String>> {
        val en = sentences(english)
        return sentences(japanese).mapNotNull { (id, ja) -> en[id]?.let { it to ja } }
    }

    private fun sentences(tsv: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (line in tsv.lineSequence()) {
            val fields = line.split('\t')
            if (fields.size >= 3 && fields[0].isNotBlank()) out.putIfAbsent(fields[0], fields[2])
        }
        return out
    }

    /**
     * The benchmark's sets: [fleurs] pairs (English, Japanese) both ways, the spoken sets, and
     * [script] into Japanese.
     */
    fun sets(fleurs: List<Pair<String, String>>, script: List<String>): List<TestSet> = listOfNotNull(
        TestSet("FLEURS", Direction.EN_JA, fleurs.map { (en, ja) -> Sentence(en, ja) }).takeIf { fleurs.isNotEmpty() },
        TestSet("Spoken", Direction.EN_JA, SPOKEN_EN.map { Sentence(it) }),
        TestSet("Test podcast", Direction.EN_JA, script.map { Sentence(it) }).takeIf { script.isNotEmpty() },
        TestSet("FLEURS", Direction.JA_EN, fleurs.map { (en, ja) -> Sentence(ja, en) }).takeIf { fleurs.isNotEmpty() },
        TestSet("Spoken", Direction.JA_EN, SPOKEN_JA.map { Sentence(it) }),
    )

    /**
     * One variant's run over a direction's sets: the [outputs] per set (null where a sentence
     * failed), each sentence's time, and memory. [error] says why it didn't run at all.
     */
    data class Run(
        val variant: Variant,
        val direction: Direction,
        val loadMs: Long? = null,
        val outputs: Map<String, List<String?>> = emptyMap(),
        val timesMs: List<Long> = emptyList(),
        val sourceChars: Int = 0,
        val peakRssBytes: Long? = null,
        val error: String? = null,
    ) {
        val medianMs: Long? get() = percentile(timesMs, 50)
        val p90Ms: Long? get() = percentile(timesMs, 90)

        /** An hour of speech at [CHARS_PER_HOUR], at this run's time per source character, in ms. */
        val hourMs: Long?
            get() = if (sourceChars == 0) {
                null
            } else {
                timesMs.sum() * (CHARS_PER_HOUR[direction.source] ?: 0) / sourceChars
            }
    }

    /** The nearest-rank [p]th percentile of [values], or null for none. */
    fun percentile(values: List<Long>, p: Int): Long? {
        if (values.isEmpty()) return null
        val sorted = values.sorted()
        val rank = Math.ceil(p / 100.0 * sorted.size).toInt().coerceIn(1, sorted.size)
        return sorted[rank - 1]
    }

    /** chrF of [run]'s outputs for [set] against its references; failed sentences count as empty. */
    fun chrf(run: Run, set: TestSet): Double? {
        val outputs = run.outputs[set.name] ?: return null
        if (!set.scored || outputs.isEmpty()) return null
        return Chrf.corpus(set.sentences.zip(outputs).map { (s, out) -> (out ?: "") to (s.reference ?: "") })
    }

    /** The "Copy all" report: settings, a line per variant and direction, then the unscored sets side by side. */
    fun report(device: String, sets: List<TestSet>, runs: List<Run>): String = buildString {
        appendLine("Translation benchmark (#88)")
        appendLine("Device: $device")
        appendLine(
            "ElanMT and M2M100 decode greedily (one best token at a time); ML Kit is as the app uses it. " +
                "\"cleaned\" is the #86 spoken cleanup the app applies before translating.",
        )
        appendLine(
            "An hour's time is projected from the time per source character over all the sets, at " +
                "${"%,d".format(Locale.US, CHARS_PER_HOUR.getValue("en"))} characters an hour of English " +
                "(150 words a minute) and ${"%,d".format(Locale.US, CHARS_PER_HOUR.getValue("ja"))} of Japanese " +
                "(300 characters a minute).",
        )
        for (direction in Direction.entries) {
            val directionSets = sets.filter { it.direction == direction }
            val directionRuns = runs.filter { it.direction == direction }
            if (directionRuns.isEmpty()) continue
            appendLine()
            appendLine("## ${direction.label}")
            for (run in directionRuns) appendLine(summary(run, directionSets))
            for (set in directionSets.filter { !it.scored }) {
                appendLine()
                appendLine("### ${set.name} (${direction.label})")
                set.sentences.forEachIndexed { i, sentence ->
                    appendLine("${i + 1}. ${sentence.text}")
                    for (run in directionRuns.filter { it.error == null }) {
                        appendLine("   ${run.variant.label}: ${run.outputs[set.name]?.getOrNull(i) ?: "(failed)"}")
                    }
                }
            }
        }
        appendLine()
        appendLine("ElanMT-BT: Mitsua, CC BY-SA 4.0. M2M100 418M: Meta, MIT. FLEURS: Google, CC BY 4.0.")
    }.trimEnd() + "\n"

    private fun summary(run: Run, sets: List<TestSet>): String {
        if (run.error != null) return "${run.variant.label}: didn't run (${run.error})"
        val parts = ArrayList<String>()
        for (set in sets) {
            chrf(run, set)?.let {
                parts +=
                    "chrF %.1f (%s %d)".format(Locale.US, it, set.name, set.sentences.size)
            }
        }
        run.loadMs?.let { parts += "load $it ms" }
        if (run.timesMs.isNotEmpty()) parts += "per sentence median ${run.medianMs} ms, p90 ${run.p90Ms} ms"
        run.hourMs?.let { parts += "an hour ≈ ${minutes(it)}" }
        run.peakRssBytes?.let { parts += "peak RSS ${it / MB} MB" }
        val failed = run.outputs.values.sumOf { list -> list.count { it == null } }
        if (failed > 0) parts += "$failed failed"
        return "${run.variant.label}: ${parts.joinToString("; ")}"
    }

    private fun minutes(ms: Long): String = "%.1f min".format(Locale.US, ms / 60_000.0)

    private const val MB = 1024 * 1024
}
