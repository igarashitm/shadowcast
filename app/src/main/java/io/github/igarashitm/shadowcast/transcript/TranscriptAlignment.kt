package io.github.igarashitm.shadowcast.transcript

import io.github.igarashitm.shadowcast.debug.Logger
import java.util.Locale
import kotlin.math.abs

/** A stretch of the audio the transcript doesn't have, such as an inserted ad, in audio time. */
data class AdSpan(val startMs: Long, val endMs: Long)

/**
 * Transcript time to audio time for a publisher transcript (#56): from transcript time
 * [Piece.fromMs] on, the audio is [Piece.offsetMs] later. [ads] are the inserted stretches in
 * between, in audio time.
 */
data class TimeMap(val pieces: List<Piece>, val ads: List<AdSpan> = emptyList()) {
    data class Piece(val fromMs: Long, val offsetMs: Long)

    val isIdentity: Boolean get() = ads.isEmpty() && pieces.all { it.offsetMs == 0L }

    /**
     * Why this map can't be right for a transcript ending at [transcriptEndMs] and audio of
     * [audioMs], or null when it can be: ads only add audio, so offsets are never negative (beyond
     * encoder padding) and never decrease, and everything must land inside the audio. A map that
     * fails is never applied or kept: on the TB336FU one with a -1790 s offset moved the first line
     * to -29:50.
     */
    fun problem(transcriptEndMs: Long, audioMs: Long): String? {
        pieces.firstOrNull { it.offsetMs < -TranscriptAligner.MAX_NEGATIVE_OFFSET_MS }?.let {
            return "a negative offset (${it.offsetMs} ms)"
        }
        pieces.zipWithNext().firstOrNull { (a, b) ->
            b.fromMs < a.fromMs || b.offsetMs < a.offsetMs - TranscriptAligner.TOLERANCE_MS
        }?.let { return "offsets that decrease" }
        if (toAudio(0) < -TranscriptAligner.MAX_NEGATIVE_OFFSET_MS) return "a start before the audio"
        if (audioMs > 0 && toAudio(transcriptEndMs) > audioMs + END_TOLERANCE_MS) return "an end after the audio"
        ads.firstOrNull { it.startMs < 0 || it.endMs < it.startMs || (audioMs > 0 && it.startMs > audioMs) }?.let {
            return "an ad outside the audio"
        }
        return null
    }

    fun toAudio(transcriptMs: Long): Long {
        val piece = pieces.lastOrNull { it.fromMs <= transcriptMs } ?: pieces.firstOrNull()
        return transcriptMs + (piece?.offsetMs ?: 0L)
    }

    /** [segments] (in transcript time) moved to audio time; indices are unchanged. */
    fun apply(segments: List<TranscriptSegment>): List<TranscriptSegment> = if (isIdentity) {
        segments
    } else {
        segments.map { s ->
            val start = toAudio(s.startMs)
            s.copy(
                startMs = start,
                endMs = toAudio(s.endMs).coerceAtLeast(start),
                words = s.words.map { it.copy(startMs = toAudio(it.startMs)) },
            )
        }
    }

    /** Each ad by the index of the first segment after it (already in audio time), to show it above that one. */
    fun adsBefore(segments: List<TranscriptSegment>): Map<Int, AdSpan> = ads.mapNotNull { ad ->
        segments.firstOrNull { it.startMs >= ad.endMs - AD_EDGE_MS }?.let { it.index to ad }
    }.toMap()

    companion object {
        val IDENTITY = TimeMap(listOf(Piece(0, 0)))

        /** Words just before an ad's estimated end still count as after it. */
        private const val AD_EDGE_MS = 2_000L

        /** Publisher end times run a little long; this much past the audio's end is still fine. */
        private const val END_TOLERANCE_MS = 30_000L
    }
}

/** Recognizes [durationMs] of audio from [fromMs]; words carry audio times. */
fun interface AudioSampler {
    suspend fun words(fromMs: Long, durationMs: Long): List<TimedWord>
}

/** How syncing a publisher transcript with its audio went, and how much audio it recognized. */
sealed interface Alignment {
    val recognizedMs: Long

    data class Aligned(val map: TimeMap, override val recognizedMs: Long) : Alignment

    data class Failed(val reason: String, override val recognizedMs: Long) : Alignment
}

/**
 * Syncs a publisher transcript with the audio actually downloaded (#56). Hosts often insert ads
 * when the episode is fetched (pre-rolls, mid-rolls, different per download), while the publisher's
 * transcript is made from the ad-free master, so its times run early by the ads before each point.
 *
 * Short samples of the audio are recognized on the device ([AudioSampler]) and matched to the
 * transcript by text ([TextAnchors]); each match gives the local offset (audio minus transcript
 * time). Inserted ads only ever add audio, so the offset never decreases along the episode: when
 * two samples agree, nothing between them needs checking. That makes an ad-free episode cost three
 * samples (start, middle, last minute), and only intervals whose ends disagree are bisected, down
 * to [GRANULARITY_MS]. Each break is then pinned with short probes to within [PRECISION_MS]: with
 * the ad's length known from the offsets on both sides, only its start has to be found.
 *
 * A sample matching nothing is assumed to lie in an ad; when no sample matches at all, the
 * transcript isn't this audio's, and syncing fails.
 *
 * Some matches are impossible and are treated as no match ([rejected]): a negative offset (ads
 * only add audio; [MAX_NEGATIVE_OFFSET_MS] allows for encoder padding), and of two samples whose
 * offsets decrease along the audio, the one with fewer anchors. On the TB336FU an ad read at 0:00
 * matched text 30 minutes into the transcript with 3 anchors (offset -1790 s), against later
 * samples with 34-75.
 */
class TranscriptAligner(
    transcript: List<TimedWord>,
    private val durationMs: Long,
    private val sampler: AudioSampler,
    private val log: Logger,
    /** Characters for Japanese, words otherwise ([TextUnits], #61). */
    private val units: TextUnits = TextUnits.WORDS,
    /** Where playback is, sampled first, so the part being listened to is placed early. */
    private val firstAtMs: Long? = null,
) {
    private val index = TextAnchors.index(transcript, units)
    private val transcriptEndMs = transcript.lastOrNull()?.startMs ?: 0L
    private var recognizedMs = 0L

    /** What a stretch of audio matched: the median offset and the audio times of its first and last anchors. */
    data class Match(val offsetMs: Long, val firstAudioMs: Long, val lastAudioMs: Long, val anchors: Int)

    private data class Sample(val startMs: Long, val match: Match?)

    suspend fun align(): Alignment {
        val samples = sortedMapOf<Long, Sample>()
        val playing = listOfNotNull(firstAtMs?.coerceIn(0, (durationMs - SAMPLE_MS).coerceAtLeast(0)))
        for (at in playing + listOf(0L, durationMs / 2, (durationMs - LAST_SAMPLE_MS).coerceAtLeast(0))) {
            if (at !in samples) samples[at] = sample(at, SAMPLE_MS)
        }
        rejected(samples)
        while (true) {
            val list = samples.values.toList()
            val split =
                list.zipWithNext().firstOrNull { (a, b) -> !settled(a, b) && b.startMs - a.startMs > GRANULARITY_MS }
                    ?: break
            val mid = (split.first.startMs + split.second.startMs) / 2
            samples[mid] = sample(mid, SAMPLE_MS)
            rejected(samples)
        }
        val matched = samples.values.filter { it.match != null }
        if (matched.isEmpty()) {
            return Alignment.Failed("none of ${samples.size} samples matched the transcript", recognizedMs).also {
                log(it)
            }
        }
        val first = matched.first().match!!
        val leading = if (abs(first.offsetMs) <= TOLERANCE_MS) 0L else first.offsetMs
        val pieces = mutableListOf(TimeMap.Piece(0, leading))
        val ads = mutableListOf<AdSpan>()
        if (leading > 0) {
            val adStart = adStart(Match(0, 0, 0, 0), first)
            ads += AdSpan(adStart, adStart + leading)
            log.i("  sync: ${seconds(leading)} before the transcript starts, from ${clock(adStart)}")
        }
        for ((a, b) in matched.map { it.match!! }.zipWithNext()) {
            if (abs(b.offsetMs - a.offsetMs) <= TOLERANCE_MS) continue
            val adStart = adStart(a, b)
            val length = b.offsetMs - a.offsetMs
            if (length > 0) ads += AdSpan(adStart, adStart + length)
            pieces += TimeMap.Piece(adStart - a.offsetMs, b.offsetMs)
            log.i("  sync: break at ${clock(adStart)}, offset ${seconds(a.offsetMs)} → ${seconds(b.offsetMs)}")
        }
        val map = TimeMap(pieces, ads)
        map.problem(transcriptEndMs, durationMs)?.let { problem ->
            return Alignment.Failed("the samples gave an impossible time map ($problem)", recognizedMs).also { log(it) }
        }
        log.i(
            "  sync: ${ads.size} inserted ${if (ads.size == 1) "stretch" else "stretches"} " +
                ads.joinToString { "${clock(it.startMs)}–${clock(it.endMs)}" } +
                "; recognized ${recognizedMs / 1000} s of ${durationMs / 1000} s audio " +
                "(${if (durationMs > 0) recognizedMs * 100 / durationMs else 0}%)",
        )
        return Alignment.Aligned(map, recognizedMs)
    }

    /**
     * Drops matches that break the order: offsets never decrease along the audio, so where two
     * neighbouring matches do, the one with fewer anchors is wrong and becomes no match.
     */
    private fun rejected(samples: MutableMap<Long, Sample>) {
        while (true) {
            val matched = samples.values.filter { it.match != null }
            val (a, b) = matched.zipWithNext().firstOrNull { (a, b) ->
                requireNotNull(b.match).offsetMs < requireNotNull(a.match).offsetMs - TOLERANCE_MS
            } ?: return
            val ma = requireNotNull(a.match)
            val mb = requireNotNull(b.match)
            val (weak, strong) = if (ma.anchors < mb.anchors) a to b else b to a
            val w = requireNotNull(weak.match)
            log.i(
                "  sync: rejected sample at ${clock(
                    weak.startMs,
                )} (offset ${seconds(w.offsetMs)}, ${w.anchors} anchors, " +
                    "out of order with ${clock(strong.startMs)}: ${seconds(requireNotNull(strong.match).offsetMs)})",
            )
            samples[weak.startMs] = Sample(weak.startMs, null)
        }
    }

    /** No break can lie between [a] and [b]: both matched with the same offset (offsets never decrease). */
    private fun settled(a: Sample, b: Sample): Boolean {
        val ma = a.match ?: return false
        val mb = b.match ?: return false
        return abs(ma.offsetMs - mb.offsetMs) <= TOLERANCE_MS
    }

    /**
     * Where the stretch between content at offset [a] and content at offset [b] starts in the audio:
     * content with [a]'s offset is known up to [Match.lastAudioMs], and content with [b]'s from
     * [Match.firstAudioMs], so the stretch starts at most its length before that.
     */
    private suspend fun adStart(a: Match, b: Match): Long {
        val length = b.offsetMs - a.offsetMs
        var lo = a.lastAudioMs
        var hi = (b.firstAudioMs - length.coerceAtLeast(0)).coerceAtLeast(lo)
        var probes = 0
        while (hi - lo > PRECISION_MS && probes < MAX_PROBES) {
            probes++
            val mid = (lo + hi) / 2
            val match = sample(mid, PROBE_MS).match
            when {
                match != null && abs(match.offsetMs - a.offsetMs) <= TOLERANCE_MS -> lo = maxOf(lo, match.lastAudioMs)

                match != null && abs(match.offsetMs - b.offsetMs) <= TOLERANCE_MS ->
                    hi = minOf(hi, (match.firstAudioMs - length.coerceAtLeast(0)).coerceAtLeast(lo))

                else -> hi = mid
            }
            if (hi < lo) hi = lo
        }
        return (lo + hi) / 2
    }

    private suspend fun sample(fromMs: Long, lengthMs: Long): Sample {
        val length = minOf(lengthMs, durationMs - fromMs).coerceAtLeast(0)
        val words = sampler.words(fromMs, length)
        recognizedMs += length
        val found = match(words)
        log.i(
            "  sync sample ${clock(fromMs)}–${clock(fromMs + length)}: " +
                (
                    found?.let { "offset ${seconds(it.offsetMs)} (${it.anchors} anchors)" }
                        ?: "no match (${words.size} words)"
                    ),
        )
        val match = found?.takeIf { it.offsetMs >= -MAX_NEGATIVE_OFFSET_MS }
        if (found != null && match == null) {
            log.i(
                "  sync: rejected sample at ${clock(
                    fromMs,
                )} (negative offset ${seconds(found.offsetMs)}: ads only add audio)",
            )
        }
        return Sample(fromMs, match)
    }

    /** Where recognized [words] sit in the transcript, if enough of them line up. */
    fun match(words: List<TimedWord>): Match? {
        val hyp = TextAnchors.tokens(words, units)
        val chain = index.chain(hyp)
        if (chain.size < MIN_ANCHORS) return null
        val offsets = chain.map { hyp[it.hyp].startMs - index.tokens[it.ref].startMs }.sorted()
        return Match(
            offsets[offsets.size / 2],
            hyp[chain.first().hyp].startMs,
            hyp[chain.last().hyp].startMs,
            chain.size,
        )
    }

    private fun log(failure: Alignment.Failed) = log.w("  sync failed: ${failure.reason}")

    private fun clock(ms: Long) = String.format(Locale.US, "%d:%02d", ms / 60_000, ms / 1000 % 60)

    private fun seconds(ms: Long) = String.format(Locale.US, "%+.1f s", ms / 1000.0)

    companion object {
        const val SAMPLE_MS = 15_000L
        const val PROBE_MS = 6_000L
        const val LAST_SAMPLE_MS = 60_000L
        const val GRANULARITY_MS = 180_000L
        const val PRECISION_MS = 1_000L
        const val MAX_PROBES = 8

        /** Offsets this close are the same: word times within a recognized phrase are estimates. */
        const val TOLERANCE_MS = 1_500L

        /** How far before the transcript the audio may start (encoder padding), before an offset is impossible. */
        const val MAX_NEGATIVE_OFFSET_MS = 2_000L

        /** Fewer matching trigrams than this could be chance. */
        const val MIN_ANCHORS = 3
    }
}
