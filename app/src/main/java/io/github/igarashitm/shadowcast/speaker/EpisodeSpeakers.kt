package io.github.igarashitm.shadowcast.speaker

import io.github.igarashitm.shadowcast.transcript.TranscriptSegment
import org.json.JSONArray
import org.json.JSONObject

/**
 * The names given to one episode's speakers (#41), kept with its transcript so they survive a
 * restart and reach phrases transcribed later. Keys are the tracker's labels ("Speaker 2").
 * [auto] says where a name the user didn't type came from ([SOURCE_PUBLISHER], [SOURCE_VOICE],
 * [SOURCE_INTRO], [SOURCE_INTRO_KNOWN], [SOURCE_MODEL], [SOURCE_MODEL_GUESS], [SOURCE_ELIMINATION]);
 * [rejected] holds names the user said a label isn't, so they are never put back on it.
 * [corrected] keeps, per label, the source of an automatic name the user renamed or rejected, for
 * the naming part of the Speaker report (#77).
 */
data class EpisodeSpeakers(
    val names: Map<String, String> = emptyMap(),
    val auto: Map<String, String> = emptyMap(),
    val rejected: Map<String, Set<String>> = emptyMap(),
    val corrected: Map<String, String> = emptyMap(),
) {
    /** What [label] shows: its name, or the label itself. */
    fun shown(label: String): String = names[label] ?: label

    /** The label a shown speaker stands for: the label named [shown], or [shown] when it is a label. */
    fun labelOf(shown: String): String = names.entries.firstOrNull { it.value == shown }?.key ?: shown

    /** The user named [label] [name]: it is theirs now, not automatic, and no longer rejected. */
    fun named(label: String, name: String) = copy(
        names = names + (label to name),
        auto = auto - label,
        rejected = rejected + (label to (rejected[label].orEmpty() - name)),
        corrected = corrections(label, name),
    )

    fun autoNamed(label: String, name: String, source: String) = copy(
        names = names + (label to name),
        auto =
            auto + (label to source),
    )

    /** The user said [label] isn't [name]: back to the label, and never [name] again for it. */
    fun rejectedName(label: String, name: String) = copy(
        names = names - label,
        auto = auto - label,
        rejected = rejected + (label to (rejected[label].orEmpty() + name)),
        corrected = corrections(label, null),
    )

    /** [corrected] after the user gives [label] [name] (null: rejects its name). */
    private fun corrections(label: String, name: String?): Map<String, String> {
        val source = auto[label] ?: return corrected
        return if (names[label] == name) corrected else corrected + (label to source)
    }

    /** Whether [label]'s name was put there automatically, so the player can offer "Not this person". */
    fun isAuto(label: String) = label in auto

    fun encode(): String = JSONObject()
        .put("names", JSONObject(names))
        .put("auto", JSONObject(auto))
        .put("rejected", JSONObject(rejected.mapValues { JSONArray(it.value.toList()) }))
        .put("corrected", JSONObject(corrected))
        .toString()

    companion object {
        const val SOURCE_PUBLISHER = "publisher"
        const val SOURCE_VOICE = "voice"

        /** Said in the episode's introductions, matching someone the feed lists (#77). */
        const val SOURCE_INTRO = "intro"

        /** Said in the introductions, matching only a name the podcast's voices already know. */
        const val SOURCE_INTRO_KNOWN = "intro-known"

        /** The last unnamed speaker, given the one host from the feed not named yet. */
        const val SOURCE_ELIMINATION = "elimination"

        /** Named by the on-device model from the introductions ([IntroPrompt]), matching the feed. */
        const val SOURCE_MODEL = "model"

        /** Named by the model, sure of an introduction, but matching no one the feed lists. */
        const val SOURCE_MODEL_GUESS = "model-guess"

        /**
         * Whether a name from [source] (null: the user's) teaches the podcast's voices. Names put
         * there by a voice match don't, nor introductions that matched only such a name: the
         * podcast learns from the user, the publisher and the feed, not from its own guesses.
         */
        fun teaches(source: String?): Boolean =
            source != SOURCE_VOICE && source != SOURCE_INTRO_KNOWN && source != SOURCE_MODEL_GUESS

        fun decode(json: String?): EpisodeSpeakers {
            if (json.isNullOrBlank()) return EpisodeSpeakers()
            return runCatching {
                val o = JSONObject(json)
                fun strings(key: String): Map<String, String> = o.optJSONObject(key)?.let { m ->
                    m.keys().asSequence().associateWith { m.getString(it) }
                }.orEmpty()
                val rejected = o.optJSONObject("rejected")?.let { m ->
                    m.keys().asSequence().associateWith { k ->
                        val a = m.getJSONArray(k)
                        (0 until a.length()).map { a.getString(it) }.toSet()
                    }
                }.orEmpty()
                EpisodeSpeakers(strings("names"), strings("auto"), rejected, strings("corrected"))
            }.getOrDefault(EpisodeSpeakers())
        }

        /** One phrase's voice as a line of the episode's voice file: segment, start, end, embedding or "-". */
        fun encodeVoice(voice: PhraseVoice): String =
            "${voice.segmentIndex}\t${voice.startMs}\t${voice.endMs}\t${voice.embedding?.let(Vectors::encode) ?: "-"}"

        /** The voices in a voice file, the last line per segment winning (a deferred embedding added later). */
        fun decodeVoices(lines: Sequence<String>): List<PhraseVoice> {
            val bySegment = LinkedHashMap<Int, PhraseVoice>()
            for (line in lines) {
                val parts = line.split('\t')
                if (parts.size != 4) continue
                val segment = parts[0].toIntOrNull() ?: continue
                val start = parts[1].toLongOrNull() ?: continue
                val end = parts[2].toLongOrNull() ?: continue
                val embedding = parts[3].takeIf { it != "-" }?.let { runCatching { Vectors.decode(it) }.getOrNull() }
                bySegment[segment] = PhraseVoice(segment, start, end, embedding ?: bySegment[segment]?.embedding)
            }
            return bySegment.values.sortedBy { it.segmentIndex }
        }
    }
}

/**
 * The speaker labels of a finished transcription (#41): [SpeakerClustering] over all phrases,
 * mapped onto the labels already shown, then named. A name the user gave wins; otherwise the
 * publisher's speakers name a label, then introductions in the episode ([IntroNames]), then the
 * podcast's remembered voices, then the model's reading of the introductions ([IntroPrompt], when
 * asked), and last the one host left ([IntroNames.eliminate]), never with a
 * name the user rejected for that label or one already used.
 */
object SpeakerFinal {
    class Result(
        /** Segment index → the speaker it shows now, for segments that change. */
        val relabelled: Map<Int, String>,
        val speakers: EpisodeSpeakers,
        /** Embeddings to remember per name for the podcast: from names the user, the publisher or the feed gave. */
        val learned: Map<String, List<FloatArray>>,
        val clusters: Int,
        /** Every introduction found (#77), used or not, for the debug log. */
        val introFindings: List<IntroNames.Finding> = emptyList(),
        /** The label named by [IntroNames.eliminate], if any. */
        val eliminated: String? = null,
        /** Labels with enough phrases still without a name, which the model can be asked about. */
        val unnamed: Set<String> = emptySet(),
        /** The opening phrases with their labels, for [IntroPrompt]. */
        val opening: List<IntroNames.Phrase> = emptyList(),
    )

    fun compute(
        phrases: List<PhraseVoice>,
        segments: List<TranscriptSegment>,
        speakers: EpisodeSpeakers,
        publisher: List<TranscriptSegment> = emptyList(),
        voices: PodcastVoices = PodcastVoices(),
        settings: ClusterSettings = ClusterSettings(),
        candidates: List<IntroNames.Candidate> = emptyList(),
        modelNames: Map<String, IntroPrompt.Answer> = emptyMap(),
    ): Result {
        val shownBySegment = segments.associate { it.index to it.speaker }
        val clusters = SpeakerClustering.cluster(phrases, settings)
        val current = phrases.map { p -> shownBySegment[p.segmentIndex]?.let { number(speakers.labelOf(it)) } }
        val numbers = SpeakerNames.stableLabels(phrases, clusters, current)
        val labels = numbers.map { n -> n.takeIf { it > 0 }?.let(SpeakerTracker::label) }

        val present = labels.filterNotNull().toSet()
        var next = EpisodeSpeakers(
            names = speakers.names.filterKeys { it in present && it !in speakers.auto },
            rejected = speakers.rejected,
            corrected = speakers.corrected,
        )
        val fromPublisher = SpeakerNames.fromPublisher(phrases, numbers, publisher)
        for ((n, name) in fromPublisher) {
            val label = SpeakerTracker.label(n)
            if (label in next.names || name in next.names.values || name in next.rejected[label].orEmpty()) continue
            next = next.autoNamed(label, name, EpisodeSpeakers.SOURCE_PUBLISHER)
        }
        val findings = mutableListOf<IntroNames.Finding>()
        val labelled = introPhrases(phrases, labels, segments)
        val intro = IntroNames.find(labelled, candidates, findings)
        for ((label, found) in intro) {
            if (label in next.names || label !in present) continue
            val used = next.names.values.any {
                IntroNames.matches(it, found.name) || IntroNames.matches(found.name, it)
            }
            if (used || found.name in next.rejected[label].orEmpty()) continue
            val source =
                if (found.candidate.fromFeed) EpisodeSpeakers.SOURCE_INTRO else EpisodeSpeakers.SOURCE_INTRO_KNOWN
            next = next.autoNamed(label, found.name, source)
        }
        val units = SpeakerClustering.units(phrases, centered = false)
        val byLabel = labels.indices.filter { labels[it] != null }.groupBy { requireNotNull(labels[it]) }
        val centroids = byLabel.mapNotNull { (label, idx) ->
            SpeakerClustering.centroid(idx.mapNotNull { units[it] })?.let { label to it }
        }.toMap()
        val unnamed = centroids.filterKeys { it !in next.names }
        val voiceNames = voices.names(
            unnamed.mapKeys { requireNotNull(number(it.key)) },
            next.rejected.mapKeys { number(it.key) ?: 0 },
        )
        for ((n, name) in voiceNames) {
            val label = SpeakerTracker.label(n)
            if (name in next.names.values) continue
            next = next.autoNamed(label, name, EpisodeSpeakers.SOURCE_VOICE)
        }
        for ((label, answer) in modelNames) {
            if (label in next.names || label !in present || answer.name in next.rejected[label].orEmpty()) continue
            if (next.names.values.any {
                    IntroNames.matches(it, answer.name) || IntroNames.matches(answer.name, it)
                }
            ) {
                continue
            }
            val source =
                if (answer.candidate?.fromFeed ==
                    true
                ) {
                    EpisodeSpeakers.SOURCE_MODEL
                } else {
                    EpisodeSpeakers.SOURCE_MODEL_GUESS
                }
            next = next.autoNamed(label, answer.name, source)
        }
        val phraseCounts = byLabel.mapValues { it.value.size }
        val eliminated = IntroNames.eliminate(phraseCounts, next.names, candidates, next.rejected)
        eliminated?.let { (label, host) -> next = next.autoNamed(label, host.name, EpisodeSpeakers.SOURCE_ELIMINATION) }

        val relabelled = HashMap<Int, String>()
        for ((i, p) in phrases.withIndex()) {
            val label = labels[i] ?: continue
            val shown = next.shown(label)
            if (shownBySegment[p.segmentIndex] != shown &&
                p.segmentIndex in shownBySegment
            ) {
                relabelled[p.segmentIndex] = shown
            }
        }
        val learned = next.names.filter { (label, _) -> EpisodeSpeakers.teaches(next.auto[label]) }
            .mapNotNull { (label, name) ->
                byLabel[label]?.mapNotNull { phrases[it].embedding }?.takeIf { it.isNotEmpty() }?.let {
                    name to
                        it
                }
            }
            .toMap()
        val stillUnnamed = phraseCounts.filter { (label, n) ->
            n >= IntroNames.MIN_PHRASES && label !in next.names
        }.keys
        return Result(
            relabelled,
            next,
            learned,
            present.size,
            findings,
            eliminated?.first,
            stillUnnamed,
            IntroNames.openingPhrases(labelled),
        )
    }

    /** The labelled phrases with their text, in order, for [IntroNames]. */
    private fun introPhrases(
        phrases: List<PhraseVoice>,
        labels: List<String?>,
        segments: List<TranscriptSegment>,
    ): List<IntroNames.Phrase> {
        val text = segments.associate { s -> s.index to s.words.joinToString(" ") { it.text } }
        return phrases.indices.mapNotNull { i ->
            val label = labels[i] ?: return@mapNotNull null
            val p = phrases[i]
            text[p.segmentIndex]?.let { IntroNames.Phrase(p.segmentIndex, p.startMs, label, it) }
        }
    }

    /** Phrases a speaker needs before a remembered voice is put on it while transcribing. */
    const val LIVE_MIN_PHRASES = 3

    /**
     * A remembered voice's name for [label] while the episode is still being transcribed, so a
     * recurring host shows by name from early on and the final pass rarely has to change it; null
     * when [label] has a name already, has too few phrases, or no voice is close enough.
     */
    fun liveName(
        label: String,
        centroid: FloatArray,
        phrases: Int,
        speakers: EpisodeSpeakers,
        voices: PodcastVoices,
    ): String? {
        if (label in speakers.names || phrases < LIVE_MIN_PHRASES) return null
        val (name, _) = voices.match(centroid, speakers.rejected[label].orEmpty()) ?: return null
        return name.takeIf { it !in speakers.names.values }
    }

    /**
     * Name → embeddings of the phrases showing it in [segments], for names the user or the
     * publisher gave: what a rename teaches the podcast's voices right away.
     */
    fun learnedFrom(
        voices: List<PhraseVoice>,
        segments: List<TranscriptSegment>,
        speakers: EpisodeSpeakers,
    ): Map<String, List<FloatArray>> {
        val taught = speakers.names.filter { (label, _) ->
            EpisodeSpeakers.teaches(speakers.auto[label])
        }.values.toSet()
        val shown = segments.associate { it.index to it.speaker }
        return voices.mapNotNull { v ->
            v.embedding?.let { e ->
                shown[v.segmentIndex]?.takeIf { it in taught }?.let {
                    it to
                        e
                }
            }
        }
            .groupBy({ it.first }, { it.second })
    }

    /** The number in a "Speaker n" label, or null for anything else. */
    fun number(label: String): Int? = label.removePrefix(SpeakerTracker.label(0).dropLast(1)).toIntOrNull()
        ?.takeIf { label == SpeakerTracker.label(it) }
}
