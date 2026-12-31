package io.github.igarashitm.shadowcast.benchmark

import io.github.igarashitm.shadowcast.transcript.SourceFacts

/** Which publisher transcript an episode's benchmark is scored against. */
enum class PublisherReference {
    /** The timed one the feed links. */
    LINKED,

    /** The untimed one the feed links (HTML or text). */
    UNTIMED,

    /** The copy saved on the device, when the feed no longer links any. */
    SAVED,
    ;

    companion object {
        /**
         * The reference for an episode with these [facts], or null for none. The benchmark finds the
         * part it needs by text ([ReferenceAlignment]), so it makes no difference whether a saved
         * copy has the publisher's times, was synced for inserted ads or was timed on the device.
         */
        fun of(facts: SourceFacts): PublisherReference? = when {
            facts.publisherUntimed -> UNTIMED
            facts.publisherLinked -> LINKED
            facts.publisherReady -> SAVED
            else -> null
        }
    }
}

/** Something the ASR benchmark can run on, and the [publisher] transcript of an episode that can serve as its reference. */
data class BenchmarkSource(
    val id: String,
    val title: String,
    val hasReference: Boolean,
    val publisher: PublisherReference? = null,
) {
    val label: String
        get() = when {
            !hasReference || isTestPodcast || isFleurs -> title
            publisher == PublisherReference.UNTIMED -> "$title (publisher transcript, untimed)"
            publisher == PublisherReference.SAVED -> "$title (saved publisher transcript)"
            else -> "$title (publisher transcript)"
        }

    /** The bundled test podcast is short and transcribed whole; episodes take a number of minutes. */
    val isTestPodcast: Boolean get() = id == BenchmarkSources.TEST_PODCAST_ID

    /** FLEURS clips, run one by one. */
    val isFleurs: Boolean get() = id == BenchmarkSources.FLEURS_ID

    /** An episode, whose span and reference file can be chosen. */
    val isEpisode: Boolean get() = !isTestPodcast && !isFleurs
}

/** The part of an episode a run covers; [label] says which, for the dialog and the report. */
data class BenchmarkSpan(val startMs: Long, val limitMs: Long, val label: String) {
    companion object {
        /** The span chosen in the dialog, unless the owner's reference [file] has times, which set it. */
        fun of(startMinutes: Int, minutes: Int, file: UserReference? = null): BenchmarkSpan {
            val chosenMs = startMinutes * 60_000L
            val lengthMs = minutes * 60_000L
            if (file == null) {
                val label = if (startMinutes > 0) "$minutes min from $startMinutes:00" else "first $minutes min"
                return BenchmarkSpan(chosenMs, lengthMs, label)
            }
            val start = file.startMs ?: chosenMs
            val limit = file.spanEndMs?.let { it - start } ?: lengthMs
            val label = "${UserReference.formatTime(start)}–${UserReference.formatTime(start + limit)}"
            return BenchmarkSpan(start, limit, label)
        }
    }
}

object BenchmarkSources {
    const val TEST_PODCAST_ID = "test-podcast"

    /** The FLEURS ja test clips (#60), downloaded on request. */
    const val FLEURS_ID = "fleurs-ja"

    /** Minutes of an episode the benchmark can transcribe. */
    val MINUTES = listOf(2, 5, 10, 20)

    /** Where in the episode it starts, in minutes, so an intro can be skipped. */
    val START_MINUTES = listOf(0, 5, 10, 20, 30, 60)

    /** What a run on [sourceId] covers, to show while it runs: [clips] of FLEURS, or [span] of an episode. */
    fun running(sourceId: String, clips: Int, span: BenchmarkSpan): String = when (sourceId) {
        TEST_PODCAST_ID -> "the whole test podcast"
        FLEURS_ID -> "$clips FLEURS clips"
        else -> span.label
    }

    /**
     * Episodes with a publisher transcript first, since their WER means something on real
     * conversational audio (the test podcast is TTS and flatters every engine), then the rest.
     */
    fun order(sources: List<BenchmarkSource>): List<BenchmarkSource> =
        sources.sortedWith(compareByDescending<BenchmarkSource> { it.hasReference }.thenBy { it.title.lowercase() })
}
