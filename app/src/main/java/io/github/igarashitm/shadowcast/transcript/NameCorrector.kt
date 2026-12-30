package io.github.igarashitm.shadowcast.transcript

/**
 * Fixes names the recognizer got wrong, using names written in the podcast's metadata (title,
 * author, episode title, show notes). ML Kit takes no vocabulary hints, so this runs after
 * recognition: a run of recognized words that sounds like a known name (same rough phonetic key,
 * similar spelling) is replaced by it, e.g. "Baldone Hardware" by "Baldwin Hardware".
 *
 * To avoid changing ordinary words, only runs that contain a capitalized word are considered, single
 * words need at least [MIN_SINGLE_LENGTH] letters, and the names themselves must look like names
 * (capitalized and not a common word).
 *
 * The recognizer capitalizes a phrase's first word and show notes capitalize sentence starts, so
 * capitalization alone let ordinary words through (device report, #45: "shield" became "Should",
 * "tech companies" became "Tech Company"). With [common] English words (a bundled word list):
 * names made only of common words are left out of the vocabulary, a recognized run of common words
 * needs a near-identical spelling ([MAX_COMMON_SPELLING_RATIO]) to be replaced, and a replacement
 * that would only change a word's number (plural or singular) is never made.
 *
 * The list lacks some words that are just as ordinary, and one of them used to give its whole run
 * the loose limits (Pixel report: "like I'm" became "Like Kimi", "am I wrong" became "Am I Using").
 * So [ordinary] also counts single letters ("I"), contractions, fillers and short acronyms as
 * common, in the names as well as in what was heard, and a run with only one other word among
 * three gets limits in between ([MAX_MOSTLY_COMMON_SPELLING_RATIO]).
 *
 * A name next to an ordinary word can lend it the loose limits as well ("host Eric" became "List
 * Eric"), so an ordinary word is never replaced by another one that isn't spelled closely.
 */
class NameCorrector(names: Collection<String>, private val common: Set<String> = emptySet()) : NameFixer {
    private class Name(val words: List<String>, val key: String, val plain: String)

    private val names: Map<Int, List<Name>> = names
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
        .map { name -> name.split(' ').filter { it.isNotEmpty() } }
        .filter { words -> !words.all(::ordinary) }
        .map { words -> Name(words, phoneticKey(words.joinToString("")), plain(words.joinToString(" "))) }
        .groupBy { it.words.size }

    override val isEmpty: Boolean get() = names.isEmpty()

    /** A correction made in a segment, for the debug log. */
    data class Change(val from: String, val to: String)

    override fun correct(segment: TranscriptSegment): Pair<TranscriptSegment, List<Change>> {
        if (names.isEmpty() || segment.words.isEmpty()) return segment to emptyList()
        val words = segment.words.toMutableList()
        val changes = ArrayList<Change>()
        var i = 0
        while (i < words.size) {
            val match = (MAX_WORDS downTo 1).firstNotNullOfOrNull { n -> match(words, i, n)?.let { n to it } }
            if (match == null) {
                i++
                continue
            }
            val (n, name) = match
            val run = words.subList(i, i + n)
            val trailing = run.last().text.takeLastWhile { !it.isLetterOrDigit() }
            val leading = run.first().text.takeWhile { !it.isLetterOrDigit() }
            changes += Change(run.joinToString(" ") { it.text }, name.words.joinToString(" "))
            for (k in 0 until n) {
                val text = name.words[k].let {
                    if (k ==
                        0
                    ) {
                        leading + it
                    } else {
                        it
                    }
                }.let { if (k == n - 1) it + trailing else it }
                words[i + k] = words[i + k].copy(text = text)
            }
            i += n
        }
        return segment.copy(words = words) to changes
    }

    private fun match(words: List<TranscriptWord>, start: Int, n: Int): Name? {
        if (start + n > words.size) return null
        val candidates = names[n] ?: return null
        val run = words.subList(start, start + n).map { it.text.trim { c -> !c.isLetterOrDigit() } }
        if (run.any { it.isEmpty() } || run.none { it.first().isUpperCase() }) return null
        val joined = run.joinToString("")
        if (n == 1 && joined.length < MIN_SINGLE_LENGTH) return null
        val heard = plain(run.joinToString(" "))
        val key = phoneticKey(joined)
        val others = run.count { !ordinary(it) }
        val mostlyOrdinary = others * 2 < n
        val maxRatio = when {
            others == 0 -> MAX_COMMON_SPELLING_RATIO
            mostlyOrdinary -> MAX_MOSTLY_COMMON_SPELLING_RATIO
            else -> MAX_SPELLING_RATIO
        }
        return candidates
            .filter { it.plain != heard && !onlyNumberDiffers(it.plain, heard) }
            .filter { !swapsOrdinaryWords(run, it.words) }
            .filter { distance(it.key, key) <= (if (key.length >= LONG_KEY && !mostlyOrdinary) 1 else 0) }
            .map { it to distance(it.plain, heard).toDouble() / maxOf(it.plain.length, heard.length) }
            .filter { (_, ratio) -> ratio <= maxRatio }
            .minByOrNull { it.second }
            ?.first
    }

    /** Writing [name] for [run] would put an ordinary word in place of a clearly different ordinary word. */
    private fun swapsOrdinaryWords(run: List<String>, name: List<String>): Boolean = run.zip(name).any { (from, to) ->
        val a = plain(from)
        val b = plain(to)
        ordinary(from) && ordinary(to) &&
            distance(a, b) > MAX_MOSTLY_COMMON_SPELLING_RATIO * maxOf(a.length, b.length)
    }

    /**
     * [word], as written, is an everyday word rather than part of a name: in [common], or one of the
     * kinds that list leaves out. Without a list nothing is, as before.
     */
    private fun ordinary(word: String): Boolean {
        if (common.isEmpty()) return false
        val text = word.replace('’', '\'').trim { !it.isLetterOrDigit() }
        val plain = plain(text)
        if (plain in common || plain in FILLERS || plain.length == 1) return true
        if (text.length <= MAX_ACRONYM_LENGTH && text.all { it.isUpperCase() }) return true
        if (text.endsWith("n't", ignoreCase = true)) return true
        val base = text.substringBeforeLast('\'', "")
        return base.isNotEmpty() && text.substringAfterLast('\'').lowercase() in CONTRACTED && ordinary(base)
    }

    companion object {
        private const val MAX_WORDS = 3
        private const val MIN_SINGLE_LENGTH = 5
        private const val LONG_KEY = 5
        private const val MAX_SPELLING_RATIO = 0.4

        /** A run of common words is replaced only when it is spelled almost like the name. */
        private const val MAX_COMMON_SPELLING_RATIO = 0.15

        /** A run with fewer other words than common ones has to sound the same and be spelled closely. */
        private const val MAX_MOSTLY_COMMON_SPELLING_RATIO = 0.25

        /** "AI", "US", "NASA": said often enough that a run around one is no sign of a name. */
        private const val MAX_ACRONYM_LENGTH = 4

        /** What a contraction adds to its word: "I'm", "they've", "that's". */
        private val CONTRACTED = setOf("m", "s", "re", "ve", "ll", "d")
        private val FILLERS = setOf("um", "umm", "uh", "uhm", "er", "erm", "hm", "hmm", "mm", "mhm", "yeah", "gotta")

        /** Where a name ends in the metadata: "The Punch List, Eric Goranson" is two names, with no "List Eric". */
        private val NAME_BREAK = Regex("[.!?:;,/\\n()\\[\\]\"“”|•]+")
        private val WORD_BREAK = Regex("\\s+")

        private val COMMON = setOf(
            "the", "and", "for", "with", "this", "that", "from", "your", "you", "our", "are", "was", "were",
            "what", "when", "where", "who", "why", "how", "but", "not", "all", "any", "can", "will", "just",
            "about", "episode", "podcast", "today", "week", "show", "new", "more", "here", "there", "they",
            "their", "them", "then", "than", "also", "some", "have", "has", "had", "its", "it's", "his", "her",
            "she", "him", "one", "two", "three", "join", "listen", "follow", "subscribe", "visit", "check",
            "english", "learning", "news", "season", "part", "monday", "tuesday", "wednesday", "thursday",
            "friday", "saturday", "sunday", "january", "february", "march", "april", "may", "june", "july",
            "august", "september", "october", "november", "december", "in", "on", "at", "of", "to", "a", "an",
            "is", "be", "we", "i", "my", "me", "if", "or", "so", "do", "it", "as", "by", "up", "out", "no",
        )

        /**
         * Names written in [texts]: runs of up to three capitalized words, and single capitalized
         * words, leaving out common words such as sentence starts ("The", "Today").
         */
        fun namesIn(texts: List<String>): List<String> {
            val out = LinkedHashSet<String>()
            for (text in texts) {
                for (sentence in text.split(NAME_BREAK)) {
                    for (run in capitalizedRuns(sentence)) addNames(run, out)
                }
            }
            return out.toList()
        }

        private fun capitalizedRuns(sentence: String): List<List<String>> {
            val runs = ArrayList<List<String>>()
            var run = ArrayList<String>()
            for (raw in sentence.split(WORD_BREAK)) {
                val word = raw.trim { !it.isLetterOrDigit() && it != '\'' }
                if (word.isNotEmpty() && word.first().isUpperCase() && word.any { it.isLetter() }) {
                    run += word
                } else if (run.isNotEmpty()) {
                    runs += run
                    run = ArrayList()
                }
            }
            if (run.isNotEmpty()) runs += run
            return runs
        }

        /** Every part of [run] of up to [MAX_WORDS] words that neither starts nor ends with a common word. */
        private fun addNames(run: List<String>, out: MutableSet<String>) {
            for (size in minOf(MAX_WORDS, run.size) downTo 1) {
                for (start in 0..run.size - size) {
                    val part = run.subList(start, start + size)
                    if (part.first().lowercase() in COMMON || part.last().lowercase() in COMMON) continue
                    if (size == 1 && part[0].length < MIN_SINGLE_LENGTH) continue
                    out += part.joinToString(" ")
                }
            }
        }

        private fun plain(text: String) = text.lowercase().filter { it.isLetterOrDigit() || it == ' ' }

        /** [a] and [b] are the same words except for a plural or singular ending ("companies", "company"). */
        internal fun onlyNumberDiffers(a: String, b: String): Boolean {
            val wa = a.split(' ')
            val wb = b.split(' ')
            return wa.size == wb.size && wa != wb && wa.zip(wb).all { (x, y) -> singular(x) == singular(y) }
        }

        private fun singular(word: String): String = when {
            word.length > 4 && word.endsWith("ies") -> word.dropLast(3) + "y"

            word.length > 4 &&
                (word.endsWith("ses") || word.endsWith("xes") || word.endsWith("ches") || word.endsWith("shes")) ->
                word.dropLast(2)

            word.length > 3 && word.endsWith("s") && !word.endsWith("ss") -> word.dropLast(1)

            else -> word
        }

        /**
         * A rough sound-alike key: letters only, common spellings of the same sound merged, vowels
         * and silent letters dropped after the first letter, doubled consonants collapsed.
         */
        internal fun phoneticKey(word: String): String {
            val w = word.lowercase().filter { it.isLetter() }
                .replace("ph", "f").replace("ck", "k").replace("sh", "x").replace("ch", "x").replace("th", "t")
                .replace("gh", "").replace("kn", "n").replace("wr", "r").replace("qu", "kw")
            if (w.isEmpty()) return ""
            val out = StringBuilder()
            for ((i, c) in w.withIndex()) {
                val next = w.getOrNull(i + 1)
                val mapped = when (c) {
                    'a', 'e', 'i', 'o', 'u', 'y' -> if (i == 0) 'a' else null
                    'w', 'h' -> if (i == 0) c else null
                    'c' -> if (next == 'e' || next == 'i' || next == 'y') 's' else 'k'
                    'q' -> 'k'
                    'g' -> if (next == 'e' || next == 'i') 'j' else 'k'
                    'z' -> 's'
                    'v' -> 'f'
                    'd' -> 't'
                    'b' -> 'p'
                    'x' -> if (i == 0) 's' else 'x'
                    else -> c
                }
                if (mapped != null && out.lastOrNull() != mapped) out.append(mapped)
            }
            return out.toString()
        }

        internal fun distance(a: String, b: String): Int {
            val row = IntArray(b.length + 1) { it }
            for (i in 1..a.length) {
                var diagonal = row[0]
                row[0] = i
                for (j in 1..b.length) {
                    val above = row[j]
                    row[j] = minOf(row[j] + 1, row[j - 1] + 1, diagonal + if (a[i - 1] == b[j - 1]) 0 else 1)
                    diagonal = above
                }
            }
            return row[b.length]
        }
    }
}
