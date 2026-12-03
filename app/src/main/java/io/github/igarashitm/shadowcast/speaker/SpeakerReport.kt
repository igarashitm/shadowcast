package io.github.igarashitm.shadowcast.speaker

/**
 * The debug Speaker report (#41): how our speaker clusters compare with the speakers a publisher
 * transcript names, for the current settings, the online tracker (at #36's 0.45 and today's
 * default) and a sweep of the settings, so the defaults can be tuned from real episodes.
 */
object SpeakerReport {
    /**
     * How long embedding took, to compare with recognition (#41 load): the [EmbeddingWindow] used
     * for every phrase, and whole phrases for the first [fullPhrases] long ones, with how alike
     * the two embeddings of a phrase were ([windowAgreement], mean cosine).
     */
    data class Load(
        val phrases: Int,
        val embeddingMs: Long,
        val audioMs: Long,
        val fullPhrases: Int = 0,
        val fullMs: Long = 0,
        val windowAgreement: Double? = null,
    ) {
        val factor: Double get() = if (audioMs > 0) embeddingMs.toDouble() / audioMs else 0.0
    }

    /** Pairwise cosine similarities summarized: count, min, mean, max. */
    data class Spread(val pairs: Int, val min: Float, val mean: Float, val max: Float) {
        override fun toString() =
            if (pairs == 0) "none" else "%d pairs, %.2f–%.2f, mean %.2f".format(pairs, min, max, mean)
    }

    /**
     * The similarity matrix in brief: phrase pairs of the same publisher speaker, of different
     * ones, and all pairs. Near-equal "same" and "different" spreads mean the embeddings can't
     * tell these voices apart, whatever the clustering does (#41 device finding).
     */
    fun similarities(
        phrases: List<PhraseVoice>,
        truth: List<String?>,
        centered: Boolean,
    ): Triple<Spread, Spread, Spread> {
        val units = SpeakerClustering.units(phrases, centered)
        val same = mutableListOf<Float>()
        val different = mutableListOf<Float>()
        val all = mutableListOf<Float>()
        val usable = phrases.indices.filter { units[it] != null && phrases[it].durationMs >= MIN_PHRASE_MS }
        for ((n, i) in usable.withIndex()) {
            for (j in usable.subList(n + 1, usable.size)) {
                val c = SpeakerClustering.dot(requireNotNull(units[i]), requireNotNull(units[j]))
                all += c
                val a = truth[i] ?: continue
                val b = truth[j] ?: continue
                if (a == b) same += c else different += c
            }
        }
        fun spread(v: List<Float>) =
            if (v.isEmpty()) Spread(0, 0f, 0f, 0f) else Spread(v.size, v.min(), v.average().toFloat(), v.max())
        return Triple(spread(same), spread(different), spread(all))
    }

    private const val MIN_PHRASE_MS = 1_000L

    fun format(title: String, phrases: List<PhraseVoice>, truth: List<String?>, load: Load, top: Int = 8): String =
        buildString {
            val known = truth.filterNotNull()
            appendLine("Speaker report for \"$title\": ${phrases.size} phrases, ${known.size} with a publisher speaker")
            appendLine(
                "Publisher speakers: " +
                    known.groupingBy { it }.eachCount().entries.joinToString { "${it.key} ${it.value}" },
            )
            appendLine(
                "Embedding: %d phrases in %d ms, %.0f ms per phrase, RTF %.2f".format(
                    load.phrases,
                    load.embeddingMs,
                    if (load.phrases > 0) load.embeddingMs.toDouble() / load.phrases else 0.0,
                    load.factor,
                ),
            )
            if (load.fullPhrases > 0) {
                appendLine(
                    (
                        "Whole phrases (first %d long ones): %.0f ms per phrase; " +
                            "window vs whole embedding cosine %s"
                        ).format(
                        load.fullPhrases,
                        load.fullMs.toDouble() / load.fullPhrases,
                        load.windowAgreement?.let { "%.2f".format(it) } ?: "-",
                    ),
                )
            }
            for (centered in listOf(false, true)) {
                val (same, different, all) = similarities(phrases, truth, centered)
                val kind = if (centered) "centered" else "raw"
                appendLine("Similarities $kind: same speaker $same; different $different; all $all")
            }
            if (known.isEmpty()) {
                for (centered in listOf(false, true)) {
                    val counts = (6..18).map { it * 0.05f }.map { t ->
                        val found = SpeakerClustering.cluster(
                            phrases,
                            ClusterSettings(t, centered = centered),
                        ).toSet().size
                        "%.2f→%d".format(t, found)
                    }
                    val kind = if (centered) "centered" else "raw"
                    appendLine("Clusters by threshold ($kind): ${counts.joinToString(" ")}")
                }
                append("No phrase overlaps a publisher speaker; this episode can't be scored.")
                return@buildString
            }
            val defaults = ClusterSettings()
            appendLine(
                "Final pass ($defaults): " +
                    SpeakerScore.format(
                        SpeakerScore.score(phrases, SpeakerClustering.cluster(phrases, defaults), truth),
                    ),
            )
            appendLine("Online at 0.45 (#36): " + SpeakerScore.format(SpeakerScore.online(phrases, truth, 0.45f)))
            appendLine(
                "Online at %.2f: ".format(SpeakerTracker.DEFAULT_THRESHOLD) +
                    SpeakerScore.format(SpeakerScore.online(phrases, truth)),
            )
            val rows = SpeakerScore.sweep(phrases, truth)
            appendLine("Sweep, best first:")
            for (row in rows.take(top)) {
                val r = row.result
                appendLine(
                    "  ${row.settings}: " +
                        "F %.2f (purity %.0f%%, coverage %.0f%%), %d clusters for %d"
                            .format(r.f, r.purity * 100, r.coverage * 100, r.found, r.truth),
                )
            }
            append("Best: ${rows.first().settings}")
        }

    /** One transcribed episode for [naming]: the labels its transcript shows and their names. */
    class NamingEntry(val title: String, val labels: Set<String>, val speakers: EpisodeSpeakers)

    /**
     * The naming part of the report (#77), toward turning speaker labels on by default: per
     * episode, each label's name and what gave it (user, publisher, intro, intro-known, voice,
     * elimination), the ones still numbered, and which automatic names the user later renamed or
     * rejected; then the totals.
     */
    fun naming(podcast: String, entries: List<NamingEntry>): String = buildString {
        appendLine("Naming for \"$podcast\": ${entries.size} episodes with speaker labels")
        val bySource = sortedMapOf<String, Int>()
        val corrected = sortedMapOf<String, Int>()
        var labels = 0
        var complete = 0
        for (e in entries) {
            val parts = e.labels.sorted().map { label ->
                val name = e.speakers.names[label]
                if (name == null) {
                    "$label unnamed"
                } else {
                    val source = e.speakers.auto[label] ?: USER
                    bySource.merge(source, 1, Int::plus)
                    "$label $name ($source)"
                }
            }
            labels += e.labels.size
            if (e.labels.isNotEmpty() && e.labels.all { it in e.speakers.names }) complete++
            for (source in e.speakers.corrected.values) corrected.merge(source, 1, Int::plus)
            val fixes = e.speakers.corrected.entries.sortedBy { it.key }.joinToString { "${it.key} (${it.value})" }
            appendLine(
                "  ${e.title}: ${parts.joinToString().ifEmpty { "no labels" }}" +
                    if (fixes.isEmpty()) "" else "; corrected: $fixes",
            )
        }
        appendLine(
            "Named ${bySource.values.sum()} of $labels labels: " +
                bySource.entries.joinToString { "${it.key} ${it.value}" }.ifEmpty { "none" },
        )
        appendLine("Episodes with every label named: $complete of ${entries.size}")
        append(
            "Automatic names the user corrected: " +
                corrected.entries.joinToString { "${it.key} ${it.value}" }.ifEmpty { "none" },
        )
    }

    private const val USER = "user"
}
