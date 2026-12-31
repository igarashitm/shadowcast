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
 * owner to judge; the synthetic test podcast's script; and the sentences lookups are asked about
 * ([LOOKUP_SENTENCES]), into Japanese, both also unscored.
 */
object TranslationBenchmark {
    enum class Direction(val source: String, val target: String, val label: String) {
        EN_JA("en", "ja", "en→ja"),
        JA_EN("ja", "en", "ja→en"),
    }

    /** What translates; [only] is the one direction it's compared in, or null for both. */
    enum class Engine(val label: String, val only: Direction? = null) {
        ML_KIT("ML Kit"),
        ELAN_MT("ElanMT-BT"),
        M2M100("M2M100 418M"),
        CAT_INT4("CAT 0.8B int4 (LiteRT-LM)", Direction.EN_JA),
        CAT_INT8("CAT 0.8B int8 (LiteRT-LM)", Direction.EN_JA),
        CAT_Q4("CAT 0.8B Q4_K_M (llama.cpp)", Direction.EN_JA),
        ;

        /** Runs on LiteRT-LM, which writes a cache of the model's weights the first time it loads one. */
        val cached: Boolean get() = this == CAT_INT4 || this == CAT_INT8

        fun translates(direction: Direction): Boolean = only == null || only == direction
    }

    /** An [engine], given the transcript as spoken or [cleaned] for translation (#86). */
    data class Variant(val engine: Engine, val cleaned: Boolean) {
        val label: String get() = engine.label + if (cleaned) " · cleaned" else ""
    }

    /**
     * What the benchmark can compare: the cleanup with ML Kit and ElanMT; M2M100 as a baseline only;
     * and CAT-Translate (#93) for the sentence translation in lookups, which are English to Japanese.
     */
    val VARIANTS = listOf(
        Variant(Engine.ML_KIT, cleaned = false),
        Variant(Engine.ML_KIT, cleaned = true),
        Variant(Engine.ELAN_MT, cleaned = false),
        Variant(Engine.ELAN_MT, cleaned = true),
        Variant(Engine.M2M100, cleaned = false),
        Variant(Engine.CAT_INT4, cleaned = false),
        Variant(Engine.CAT_INT8, cleaned = false),
        Variant(Engine.CAT_Q4, cleaned = false),
    )

    /** The variants chosen at first: all but CAT-Translate, whose large files few need. */
    val DEFAULT_VARIANTS = VARIANTS.filter { it.engine.only == null }

    /** The runs [settings] asks for, in the report's order; a variant is left out where it doesn't translate. */
    fun runs(settings: TranslationBenchmarkSettings): List<Pair<Variant, Direction>> =
        Direction.entries.filter { it in settings.runDirections }.flatMap { direction ->
            VARIANTS.filter { it in settings.variants && it.engine.translates(direction) }.map { it to direction }
        }

    /** One sentence, its [reference] translation if there is one, and the [expression] it tests, for the report. */
    data class Sentence(val text: String, val reference: String? = null, val expression: String? = null)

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

    /** The name of the set of sentences with an expression to look up (#73). */
    const val LOOKUP_SENTENCES = "Lookup sentences"

    /** Written for [LOOKUP_SENTENCES], each with the expression it tests; they follow the LLM lookup benchmark's. */
    private val LOOKUP_EN = listOf(
        "bite the bullet" to
            "The old laptop kept crashing during meetings, so I finally bit the bullet and bought a new one.",
        "pick up" to
            "I lived in Osaka for two years, and I picked up a bit of the local dialect just by listening.",
        "address" to
            "We know the app drains the battery, and we plan to address that in the next release.",
        "rigor" to
            "The study got a lot of attention, but other scientists questioned the rigor of its methods.",
        "sleep on it" to
            "It's a big decision, so don't answer now. Sleep on it and call me tomorrow.",
        "jagged" to
            "These systems have a jagged set of skills: they can solve hard math problems and then fail at " +
            "counting letters.",
        "table" to
            "The committee ran out of time, so they tabled the proposal until the next meeting in March.",
        "figure out" to
            "The instructions were useless, but my daughter figured out how to put the shelf together in ten minutes.",
        "fall through" to
            "We were about to buy the house, but the deal fell through when the bank refused the loan.",
        "particular" to
            "My grandfather is very particular about his coffee, so he never lets anyone else make it.",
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
     * [script] and the [lookups] into Japanese.
     */
    fun sets(
        fleurs: List<Pair<String, String>>,
        script: List<String>,
        lookups: List<LlmLookupBenchmark.Item>,
    ): List<TestSet> = listOfNotNull(
        TestSet("FLEURS", Direction.EN_JA, fleurs.map { (en, ja) -> Sentence(en, ja) }).takeIf { fleurs.isNotEmpty() },
        TestSet("Spoken", Direction.EN_JA, SPOKEN_EN.map { Sentence(it) }),
        TestSet("Test podcast", Direction.EN_JA, script.map { Sentence(it) }).takeIf { script.isNotEmpty() },
        lookupSentences(lookups),
        TestSet("FLEURS", Direction.JA_EN, fleurs.map { (en, ja) -> Sentence(ja, en) }).takeIf { fleurs.isNotEmpty() },
        TestSet("Spoken", Direction.JA_EN, SPOKEN_JA.map { Sentence(it) }),
    )

    /** [LOOKUP_SENTENCES]: the English sentences [items] explains in Japanese, then [LOOKUP_EN]. */
    fun lookupSentences(items: List<LlmLookupBenchmark.Item>): TestSet = TestSet(
        LOOKUP_SENTENCES,
        Direction.EN_JA,
        items.filter { it.group == "en-ja" }.map { Sentence(it.sentence, expression = it.expression) } +
            LOOKUP_EN.map { (expression, text) -> Sentence(text, expression = expression) },
    )

    /**
     * Which of a direction's [sets] count for the times: all but [LOOKUP_SENTENCES], so they stay
     * comparable with reports from before it was added, unless it's the only one.
     */
    fun timed(sets: List<TestSet>): List<TestSet> = sets.filter { it.name != LOOKUP_SENTENCES }.ifEmpty { sets }

    /**
     * One variant's run over a direction's sets: the [outputs] per set (null where a sentence
     * failed), the time of each sentence in the [timed] sets, and memory. [error] says why it didn't run at all.
     */
    data class Run(
        val variant: Variant,
        val direction: Direction,
        val loadMs: Long? = null,
        val outputs: Map<String, List<String?>> = emptyMap(),
        val timesMs: List<Long> = emptyList(),
        val sourceChars: Int = 0,
        val peakRssBytes: Long? = null,
        /** The app's memory before loading: more than usual means an earlier run left some behind. */
        val startRssBytes: Long? = null,
        /** The load that wrote the runtime's cache, when this run did; [loadMs] is always one with the cache there. */
        val firstLoad: FirstLoad? = null,
        /** The runtime's cache of the model's weights on disk, or null for an engine without one. */
        val cacheBytes: Long? = null,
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

    /** How long loading without a cache took, and the app's peak memory in it. */
    data class FirstLoad(val ms: Long, val peakRssBytes: Long?)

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
            "ElanMT, M2M100 and CAT decode greedily (one best token at a time); ML Kit is as the app uses it. " +
                "\"cleaned\" is the #86 spoken cleanup the app applies before translating.",
        )
        appendLine(
            "One model is loaded at a time and closed before the next. Peak RSS is the whole app's memory, sampled " +
                "within each run; \"before\" is what it had when the run started, including anything an earlier " +
                "run didn't give back. If that differs much between runs, run them one by one after restarting the app.",
        )
        val timedNames = timed(sets).map { it.name }.distinct()
        appendLine("Times per sentence and an hour's time are from these sets: ${timedNames.joinToString()}.")
        appendLine(
            "An hour's time is projected from the time per source character, at " +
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
                    appendLine("${i + 1}. ${sentence.text}" + sentence.expression?.let { " [$it]" }.orEmpty())
                    for (run in directionRuns.filter { it.error == null }) {
                        appendLine("   ${run.variant.label}: ${run.outputs[set.name]?.getOrNull(i) ?: "(failed)"}")
                    }
                }
            }
        }
        appendLine()
        appendLine(
            "ElanMT-BT: Mitsua, CC BY-SA 4.0. M2M100 418M: Meta, MIT. CAT-Translate: CyberAgent, MIT. FLEURS: Google, CC BY 4.0.",
        )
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
        run.firstLoad?.let { first ->
            parts += "first load ${first.ms} ms" + first.peakRssBytes?.let { ", peak RSS ${it / MB} MB" }.orEmpty()
        }
        run.loadMs?.let { parts += "load $it ms" }
        run.cacheBytes?.let { bytes ->
            parts += "cache ${bytes / MB} MB" + if (run.firstLoad == null) " (there before this run)" else ""
        }
        if (run.timesMs.isNotEmpty()) parts += "per sentence median ${run.medianMs} ms, p90 ${run.p90Ms} ms"
        run.hourMs?.let { parts += "an hour ≈ ${minutes(it)}" }
        run.peakRssBytes?.let { peak ->
            parts += "peak RSS ${peak / MB} MB" + run.startRssBytes?.let { " (before ${it / MB} MB)" }.orEmpty()
        }
        val failed = run.outputs.values.sumOf { list -> list.count { it == null } }
        if (failed > 0) parts += "$failed failed"
        return "${run.variant.label}: ${parts.joinToString("; ")}"
    }

    private fun minutes(ms: Long): String = "%.1f min".format(Locale.US, ms / 60_000.0)

    private const val MB = 1024 * 1024
}
