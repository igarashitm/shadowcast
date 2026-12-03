package io.github.igarashitm.shadowcast.speaker

import io.github.igarashitm.shadowcast.feed.FeedPerson
import io.github.igarashitm.shadowcast.feed.FeedText

/**
 * Names speakers from how an episode opens (#77): "I'm Dave, and with me as always is Jamison".
 *
 * A said name is only taken when it matches a [Candidate]: someone the feed lists
 * (`<podcast:person>`, `itunes:author`, full names in the show's and the episode's descriptions)
 * or a name the podcast's voices already learned. First names match full names ("Dave" ↔
 * "Dave Smith"), and a label gets the full name when only one candidate matches. The rules are
 * English for now (Japanese with #44); where they find nothing, [eliminate] can still name the
 * last unnamed label after the one host left.
 */
object IntroNames {
    /** Someone a speaker could be. [host] candidates are the show's regulars, used by [eliminate]. */
    data class Candidate(val name: String, val host: Boolean, val fromFeed: Boolean)

    /** One phrase of the episode, with the speaker label it shows. */
    data class Phrase(val index: Int, val startMs: Long, val label: String, val text: String)

    /**
     * A name found for [label]: by which [pattern], in which [phrase] (an index, never its text, for
     * the debug log), and the [candidate] it matched.
     */
    data class Finding(
        val label: String,
        val name: String,
        val pattern: String,
        val phrase: Int,
        val candidate: Candidate,
    )

    /** How far into the episode introductions are looked for, from its first phrase. */
    const val OPENING_MS = 180_000L

    /** Each label's first phrases are looked at too, for a guest introduced later. */
    const val FIRST_PHRASES_PER_LABEL = 3

    /** Phrases a label needs to count for [eliminate]; fewer is usually a stray cluster. */
    const val MIN_PHRASES = 3

    /**
     * Candidate names, most trusted first, one per name: the feed's people, the author, full names
     * in the descriptions (not the show's or the episode's own title), then [learned] voices.
     */
    fun candidates(
        showPersons: List<FeedPerson>,
        episodePersons: List<FeedPerson>,
        author: String?,
        showDescription: String?,
        episodeDescription: String?,
        learned: Collection<String>,
        titles: List<String> = emptyList(),
    ): List<Candidate> {
        val titleWords = titles.flatMap { words(it) }.toSet()
        val out = LinkedHashMap<String, Candidate>()
        fun add(name: String, host: Boolean, fromFeed: Boolean) {
            val key = words(name).joinToString(" ")
            if (key.isEmpty()) return
            val known = out[key]
            if (known == null ||
                (host && !known.host)
            ) {
                out[key] = Candidate(name.trim(), host, fromFeed || known?.fromFeed == true)
            }
        }
        for (p in showPersons) add(p.name, p.isHost, true)
        for (p in episodePersons) add(p.name, p.isHost, true)
        author?.let { a ->
            for (name in a.split(AUTHOR_SEPARATORS)) {
                if (words(name).size in
                    1..3
                ) {
                    add(name, true, true)
                }
            }
        }
        for (name in fullNames(showDescription, titleWords)) add(name, true, true)
        for (name in fullNames(episodeDescription, titleWords)) add(name, false, true)
        for (name in learned) add(name, true, false)
        return out.values.toList()
    }

    /**
     * Label → name from the introductions in [phrases] (in order): a self-introduction names its
     * own label, an introduction of someone else names the next label that speaks. A label whose
     * findings disagree, or a name found for two labels, is left out; [findings] gets every match.
     */
    fun find(
        phrases: List<Phrase>,
        candidates: List<Candidate>,
        findings: MutableList<Finding> = mutableListOf(),
    ): Map<String, Finding> {
        if (phrases.isEmpty() || candidates.isEmpty()) return emptyMap()
        val opening = opening(phrases)
        for ((i, phrase) in phrases.withIndex()) {
            if (phrase.index !in opening) continue
            for (pattern in PATTERNS) {
                for (match in pattern.regex.findAll(phrase.text)) {
                    val said = match.groups[NAME_GROUP]?.value ?: continue
                    val (name, candidate) = resolve(said, candidates) ?: continue
                    val label = if (pattern.self) {
                        phrase.label
                    } else {
                        phrases.drop(i + 1).firstOrNull { it.label != phrase.label }?.label ?: continue
                    }
                    findings += Finding(label, name, pattern.name, phrase.index, candidate)
                }
            }
        }
        return decide(findings)
    }

    /**
     * The last unnamed label after the one host left: when every label but one (of those with
     * [MIN_PHRASES]) is named, at least one is, and exactly one of the feed's hosts isn't among the
     * names, that label is them. Null otherwise, or when the user rejected that name for it.
     */
    fun eliminate(
        phrasesPerLabel: Map<String, Int>,
        names: Map<String, String>,
        candidates: List<Candidate>,
        rejected: Map<String, Set<String>> = emptyMap(),
    ): Pair<String, Candidate>? {
        val labels = phrasesPerLabel.filterValues { it >= MIN_PHRASES }.keys
        val unnamed = labels.filter { it !in names }
        if (unnamed.size != 1 || labels.size < 2) return null
        val label = unnamed.single()
        val left = candidates.filter { c -> c.host && c.fromFeed && names.values.none { matches(it, c.name) } }
        val host = left.singleOrNull() ?: return null
        return (label to host).takeIf { host.name !in rejected[label].orEmpty() }
    }

    /** Whether [said] names [candidate]: the same name, or its first name(s). */
    fun matches(said: String, candidate: String): Boolean {
        val s = words(said)
        val c = words(candidate)
        return s.isNotEmpty() && s.size <= c.size && c.subList(0, s.size) == s
    }

    /**
     * The name to show for [said] and the candidate it matched, trying its longest start first
     * ("Dave Smith here" → "Dave Smith", "Dave and" → "Dave"): the candidate's full name when only
     * one matches, else the name as said.
     */
    fun resolve(said: String, candidates: List<Candidate>): Pair<String, Candidate>? {
        val tokens = said.trim().split(SPACES)
        for (n in minOf(tokens.size, 3) downTo 1) {
            val part = tokens.take(n).joinToString(" ").trimEnd(*TRAILING)
            val found = candidates.filter { matches(part, it.name) }
            if (found.isEmpty()) continue
            val shown = if (found.size == 1) found.single().name else part
            return shown to found.first()
        }
        return null
    }

    private fun decide(findings: List<Finding>): Map<String, Finding> {
        val byLabel = HashMap<String, Finding>()
        for ((label, list) in findings.groupBy { it.label }) {
            val votes = list.groupBy { it.name }.mapValues { it.value.size }
            val best = votes.values.max()
            val top = votes.filterValues { it == best }.keys
            if (top.size == 1) byLabel[label] = list.first { it.name == top.single() }
        }
        val counts = findings.groupingBy { it.label to it.name }.eachCount()
        val out = HashMap<String, Finding>()
        for ((name, list) in byLabel.values.groupBy { it.name }) {
            val best = list.maxOf { counts.getValue(it.label to name) }
            val winners = list.filter { counts.getValue(it.label to name) == best }
            winners.singleOrNull()?.let { out[it.label] = it }
        }
        return out
    }

    /** The phrases introductions are looked for in: the opening and each label's first phrases, in order. */
    fun openingPhrases(phrases: List<Phrase>): List<Phrase> {
        if (phrases.isEmpty()) return emptyList()
        val opening = opening(phrases)
        return phrases.filter { it.index in opening }
    }

    private fun opening(phrases: List<Phrase>): Set<Int> {
        val start = phrases.minOf { it.startMs }
        val firstOfLabel = phrases.groupBy { it.label }.values.flatMap { it.take(FIRST_PHRASES_PER_LABEL) }
        return (phrases.filter { it.startMs - start <= OPENING_MS } + firstOfLabel).map { it.index }.toSet()
    }

    private fun fullNames(description: String?, titleWords: Set<String>): List<String> {
        val text = FeedText.plain(description)
        return FULL_NAME.findAll(text).map { it.value }.filter { name ->
            val w = words(name)
            w.first() !in NOT_FIRST_NAMES && !titleWords.containsAll(w)
        }.toList()
    }

    private fun words(text: String): List<String> =
        text.lowercase().split(SPACES).map { it.trim(*TRAILING) }.filter { it.isNotEmpty() }

    private class Pattern(val name: String, val self: Boolean, regex: String) {
        val regex = Regex(regex, RegexOption.IGNORE_CASE)
    }

    private const val NAME_GROUP = "name"
    private const val NAME = "(?<name>\\p{L}[\\p{L}'’-]*(?:\\s+\\p{L}[\\p{L}'’-]*){0,2})"
    private const val ROLE = "(?:(?:my|our)\\s+(?:co-?host|host|friend|guest)\\s+)?"
    private val PATTERNS = listOf(
        Pattern("I'm", true, "\\bI(?:'m|’m| am)\\s+(?:your\\s+(?:co-?)?host\\s*,?\\s+)?$NAME"),
        Pattern("my name is", true, "\\bmy name is\\s+$NAME"),
        Pattern("this is", true, "\\bthis is\\s+(?:your\\s+(?:co-?)?host\\s*,?\\s+)?$NAME"),
        Pattern("X here", true, "(?:^|[.,!?]\\s*)$NAME\\s+here\\b"),
        Pattern(
            "with me is",
            false,
            "\\bwith me\\s+(?:(?:as always|today|again|here|this week)\\s*,?\\s+)?(?:is|are)\\s+$ROLE$NAME",
        ),
        Pattern("joined by", false, "\\bjoined\\s+(?:(?:as always|today|again|this week)\\s+)?by\\s+$ROLE$NAME"),
        Pattern("here with", false, "\\bhere with\\s+$ROLE$NAME"),
        Pattern("our guest is", false, "\\bour guest\\s+(?:(?:today|this week)\\s+)?is\\s+$NAME"),
    )

    private val SPACES = Regex("\\s+")
    private val TRAILING = charArrayOf('.', ',', '!', '?', ';', ':', '"', '“', '”', '(', ')', '\'', '’')
    private val AUTHOR_SEPARATORS = Regex("\\s*(?:,|&|\\band\\b|/)\\s*")
    private val FULL_NAME =
        Regex("\\b\\p{Lu}\\p{Ll}+(?:['’-]\\p{Lu}?\\p{Ll}+)?(?:\\s+\\p{Lu}\\p{Ll}+(?:['’-]\\p{Lu}?\\p{Ll}+)?){1,2}\\b")

    /** Capitalized words that start a sentence or a title, not a name. */
    private val NOT_FIRST_NAMES = setOf(
        "the", "this", "that", "these", "those", "in", "on", "at", "and", "or", "but", "if", "it", "a", "an",
        "for", "from", "with", "about", "all", "each", "every", "our", "your", "my", "we", "you", "they",
        "he", "she", "his", "her", "their", "join", "listen", "subscribe", "support", "follow", "visit",
        "check", "find", "get", "send", "email", "leave", "rate", "review", "learn", "read", "watch", "see",
        "episode", "podcast", "show", "season", "part", "today", "new", "how", "what", "why", "when",
        "where", "who", "which", "is", "are", "was", "do", "does", "can", "will", "please", "thanks",
        "thank", "welcome", "hello", "hi", "hey", "monday", "tuesday", "wednesday", "thursday", "friday",
        "saturday", "sunday", "january", "february", "march", "april", "may", "june", "july", "august",
        "september", "october", "november", "december", "apple", "google", "spotify", "youtube",
        "patreon", "twitter", "instagram", "facebook", "linkedin", "discord", "music", "theme", "intro",
        "outro", "special", "bonus", "free", "more", "best", "top", "big", "first", "last", "next",
    )
}
