package io.github.igarashitm.shadowcast.benchmark

/** An episode the ASR benchmark can run on, and whether a publisher transcript can serve as its reference. */
data class BenchmarkSource(val id: String, val title: String, val hasReference: Boolean, val untimed: Boolean = false) {
    val label: String
        get() = when {
            !hasReference || isTestPodcast || isFleurs -> title
            untimed -> "$title (publisher transcript, untimed)"
            else -> "$title (publisher transcript)"
        }

    /** The bundled test podcast is short and transcribed whole; episodes take a number of minutes. */
    val isTestPodcast: Boolean get() = id == BenchmarkSources.TEST_PODCAST_ID

    /** FLEURS clips, run one by one. */
    val isFleurs: Boolean get() = id == BenchmarkSources.FLEURS_ID

    /** An episode, whose span and reference file can be chosen. */
    val isEpisode: Boolean get() = !isTestPodcast && !isFleurs
}

object BenchmarkSources {
    const val TEST_PODCAST_ID = "test-podcast"

    /** The FLEURS ja test clips (#60), downloaded on request. */
    const val FLEURS_ID = "fleurs-ja"

    /** Minutes of an episode the benchmark can transcribe. */
    val MINUTES = listOf(2, 5, 10, 20)

    /** Where in the episode it starts, in minutes, so an intro can be skipped. */
    val START_MINUTES = listOf(0, 5, 10, 20, 30, 60)

    /**
     * Episodes with a publisher transcript first, since their WER means something on real
     * conversational audio (the test podcast is TTS and flatters every engine), then the rest.
     */
    fun order(sources: List<BenchmarkSource>): List<BenchmarkSource> =
        sources.sortedWith(compareByDescending<BenchmarkSource> { it.hasReference }.thenBy { it.title.lowercase() })
}
