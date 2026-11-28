package io.github.igarashitm.shadowcast.speaker

/**
 * The debug Speaker report (#41): how our speaker clusters compare with the speakers a publisher
 * transcript names, for the current settings, the online tracker (at #36's 0.45 and today's
 * default) and a sweep of the settings, so the defaults can be tuned from real episodes.
 */
object SpeakerReport {
    /** How long embedding took, to compare with recognition (#41 load). */
    data class Load(val phrases: Int, val embeddingMs: Long, val audioMs: Long) {
        val factor: Double get() = if (audioMs > 0) embeddingMs.toDouble() / audioMs else 0.0
    }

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
            if (known.isEmpty()) {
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
}
