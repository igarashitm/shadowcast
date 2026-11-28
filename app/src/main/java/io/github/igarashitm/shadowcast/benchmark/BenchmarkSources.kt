package io.github.igarashitm.shadowcast.benchmark

/** An episode the ASR benchmark can run on, and whether a publisher transcript can serve as its reference. */
data class BenchmarkSource(val id: String, val title: String, val hasReference: Boolean) {
    val label: String get() = if (hasReference && !isTestPodcast) "$title (publisher transcript)" else title

    /** The bundled test podcast is short and transcribed whole; episodes take a number of minutes. */
    val isTestPodcast: Boolean get() = id == BenchmarkSources.TEST_PODCAST_ID
}

object BenchmarkSources {
    const val TEST_PODCAST_ID = "test-podcast"

    /** Minutes of an episode the benchmark can transcribe. */
    val MINUTES = listOf(2, 5, 10)

    /**
     * Episodes with a publisher transcript first, since their WER means something on real
     * conversational audio (the test podcast is TTS and flatters every engine), then the rest.
     */
    fun order(sources: List<BenchmarkSource>): List<BenchmarkSource> =
        sources.sortedWith(compareByDescending<BenchmarkSource> { it.hasReference }.thenBy { it.title.lowercase() })

    /** The reference words spoken in the first [limitMs], from timed transcript words. */
    fun referenceText(words: List<Pair<String, Long>>, limitMs: Long?): String =
        words.filter { (_, startMs) -> limitMs == null || startMs < limitMs }.joinToString(" ") { it.first }
}
