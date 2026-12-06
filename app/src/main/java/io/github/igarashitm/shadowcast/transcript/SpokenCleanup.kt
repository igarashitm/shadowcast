package io.github.igarashitm.shadowcast.transcript

import io.github.igarashitm.shadowcast.language.JapaneseWords

/**
 * Cleans spoken English before it's sent to the translator (#86); the transcript itself is never
 * changed. ML Kit's translator learned mostly from written text, so conversational fillers come
 * out wrong (filler "like" as 好き). The rules are conservative: a missed filler only gives the
 * translation it had before, but a real word removed changes the meaning, so each rule needs the
 * marker set off (by commas, or at the start of the sentence) or a specific neighbour.
 *
 * Japanese is cleaned by Kuromoji's parts of speech: fillers (えー, えっと, うーん), and あの,
 * その, なんか, まあ only where a 、, a ー or a pause follows them, whatever their tag (Kuromoji calls
 * なんか a filler in なんか食べたい too), so あの人, その時 and なんか食べたい stay; particles, sentence-final ね and よ included, are never dropped. That tokenizes, so call
 * it off the main thread. Other languages pass through unchanged.
 */
object SpokenCleanup {
    private const val ENGLISH = "en"

    private val HESITATION = Regex("(?i)(?<![\\w'])(?:u+m+|u+h+|e+r+m*|h+m+)(?![\\w'])\\s*,?")

    /** Discourse markers dropped when they stand alone between commas or at a clause edge. */
    private val MARKERS = listOf("you know", "i mean", "basically", "literally", "sort of", "kind of", "like")

    /** Sentence-initial markers dropped only when a comma follows. */
    private val OPENERS = Regex("(?i)^(?:so|well|actually|like|basically)\\s*,\\s*")

    /** Words before "kind of"/"sort of" that make it a hedge ("it's kind of weird"), not a noun ("a kind of music"). */
    private val HEDGE_BEFORE = setOf(
        "is", "was", "were", "are", "am", "be", "been", "feel", "feels", "felt", "seem", "seems", "seemed",
        "look", "looks", "looked", "get", "got", "i", "we", "you", "they", "he", "she", "just", "really",
    )

    /** Before "like" + a number, these make "like" the verb ("I like two of them"). */
    private val LIKE_AS_VERB_BEFORE = setOf(
        "i", "you", "we", "they", "he", "she", "don't", "doesn't", "didn't", "would", "really", "also", "do",
        "does", "did", "i'd", "you'd", "we'd", "they'd", "to",
    )

    private val NUMBER = Regex(
        "(?i)(?:\\d[\\d,.]*|a few|a couple|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|" +
            "fifteen|twenty|thirty|forty|fifty|sixty|seventy|eighty|ninety|a hundred|hundred|a thousand|half)\\b",
    )

    /** Quotative "be like" ("I was like, …", "she's like “…”"): only with a comma, quote or ellipsis after it. */
    private val QUOTATIVE = Regex(
        "(?i)\\b(i|he|she|they|we|you)(?:\\s+(?:was|were|is|am|are)|'m|'s|'re)\\s+like(?=\\s*[,\"“'‘…])",
    )

    /** Words that are often repeated on purpose ("that that", "had had"), so a repeat stays. */
    private val REPEAT_ALLOWED = setOf("that", "had", "do", "did", "is")

    private const val JAPANESE = "ja"
    private const val FILLER = "フィラー"
    private const val INTERJECTION = "感動詞"
    private val HESITATIONS_JA = setOf("えー", "えっと", "えーと", "ええと", "うーん", "んー", "あー", "えーっと")

    /** Hesitations Kuromoji splits (えっ + と), dropped as text at the start or after 、 or 。 first. */
    private val HESITATION_JA_TEXT = Regex("(^|[、。])\\s*(?:えーっと|えっと|えーと|ええと|えー+|うー+ん|んー+|あー+)、?")

    /** Words that are fillers only when a pause follows them: before 、, ー or the end. */
    private val FILLERS_BEFORE_PAUSE = setOf("あの", "その", "なんか", "まあ", "ま")

    /** Parts of speech whose words, said twice in a row, are a disfluency (私、私は → 私は); not adverbs (まあまあ). */
    private val REPEATABLE_JA = setOf("名詞", "動詞", "形容詞", "連体詞")
    private val PAUSE = setOf("、", "ー", "…", "　", " ")

    /** [text] as the translator gets it, for a transcript in [language] (a code). */
    fun forTranslation(text: String, language: String): String {
        if (language.startsWith(JAPANESE)) return japanese(text)
        if (!language.startsWith(ENGLISH)) return text
        val capital = text.firstOrNull()?.isUpperCase() == true
        var s = text.replace(HESITATION, " ")
        s = QUOTATIVE.replace(s) { m -> "${m.groupValues[1]} said" }
        s = likeAsAbout(s)
        s = setOffMarkers(s)
        s = hedges(s)
        s = repeats(s)
        s = tidy(s)
        repeat(2) { s = s.replaceFirst(OPENERS, "") }
        s = tidy(s)
        if (capital && s.isNotEmpty()) s = s.replaceFirstChar { it.uppercaseChar() }
        return s.ifEmpty { text }
    }

    /** "like" + a number or quantity becomes "about", unless the word before makes it the verb. */
    private fun likeAsAbout(s: String): String {
        val words = s.split(' ')
        val out = words.toMutableList()
        for (i in words.indices) {
            if (!words[i].equals("like", ignoreCase = true)) continue
            val rest = words.drop(i + 1).joinToString(" ")
            if (!NUMBER.matchesAt(rest, 0)) continue
            val before = words.getOrNull(i - 1)?.lowercase()?.trim(',', '.')
            if (before == null || before in LIKE_AS_VERB_BEFORE) continue
            out[i] = "about"
        }
        return out.joinToString(" ")
    }

    /**
     * A marker that is a whole comma-delimited part of the sentence (", you know,"), dropped with
     * the commas that set it off: the parts around it join as one ("it was, like, huge" → "it was
     * huge").
     */
    private fun setOffMarkers(s: String): String {
        val parts = s.split(',')
        if (parts.size < 2) return s
        val ending = parts.last().trim().takeLastWhile { it in ".?!" }
        val isMarker = parts.map { it.isNotBlank() && it.trim().trimEnd('.', '?', '!').lowercase() in MARKERS }
        if (isMarker.none { it }) return s
        val out = StringBuilder()
        var joinWithSpace = false
        for ((i, part) in parts.withIndex()) {
            if (isMarker[i]) {
                joinWithSpace = out.isNotEmpty()
                continue
            }
            if (out.isNotEmpty()) out.append(if (joinWithSpace) " " else ",")
            out.append(part)
            joinWithSpace = false
        }
        val joined = out.toString().trim()
        return if (ending.isNotEmpty() && !joined.endsWith(ending)) joined.trimEnd(',') + ending else joined
    }

    /** "kind of"/"sort of" as a hedge after a verb of being or a subject ("it's kind of weird"). */
    private fun hedges(s: String): String {
        val words = s.split(' ').toMutableList()
        var i = 0
        while (i < words.size - 1) {
            val pair = "${words[i]} ${words[i + 1]}".lowercase()
            if (pair == "kind of" || pair == "sort of") {
                val before = words.getOrNull(i - 1)?.lowercase()?.trim(',')
                val hedge = before != null && (
                    before in HEDGE_BEFORE || before.endsWith("'s") ||
                        before.endsWith("'re") || before.endsWith("'m")
                    )
                if (hedge && i + 2 < words.size) {
                    words.removeAt(i)
                    words.removeAt(i)
                    continue
                }
            }
            i++
        }
        return words.joinToString(" ")
    }

    /** "I I think", "the the": a word said twice in a row once, except words often repeated on purpose. */
    private fun repeats(s: String): String {
        val words = s.split(' ')
        val out = ArrayList<String>(words.size)
        for (word in words) {
            val previous = out.lastOrNull()
            val bare = word.lowercase()
            if (previous != null && previous.lowercase() == bare && bare.all { it.isLetter() || it == '\'' } &&
                bare !in REPEAT_ALLOWED
            ) {
                continue
            }
            out += word
        }
        return out.joinToString(" ")
    }

    private fun tidy(s: String): String = s
        .replace(Regex("\\s+"), " ")
        .replace(Regex("\\s+([,.?!])"), "$1")
        .replace(Regex(",(\\s*,)+"), ",")
        .replace(Regex(",\\s*([.?!])"), "$1")
        .replace(Regex("^[\\s,]+"), "")
        .trim()

    private fun japanese(text: String): String {
        val tokens = JapaneseWords.morphemes(text.replace(HESITATION_JA_TEXT, "$1"))
        if (tokens.isEmpty()) return text
        val kept = ArrayList<JapaneseWords.Morpheme>(tokens.size)
        var i = 0
        while (i < tokens.size) {
            val t = tokens[i]
            val next = tokens.getOrNull(i + 1)?.surface
            val pauseAfter = next == null || next in PAUSE || next.startsWith("ー")
            val maybeWord = t.surface in FILLERS_BEFORE_PAUSE
            val filler = if (maybeWord) {
                pauseAfter && next != null
            } else {
                t.pos == FILLER || (t.pos == INTERJECTION && t.surface.replace(Regex("ー+"), "ー") in HESITATIONS_JA)
            }
            if (filler) {
                i++
                while (i < tokens.size && (tokens[i].surface == "、" || tokens[i].surface.all { it == 'ー' })) i++
                continue
            }
            val previous = kept.lastOrNull()
            val repeated = previous != null && previous.surface == t.surface && t.pos in REPEATABLE_JA &&
                t.surface.length >= 2
            if (repeated) {
                i++
                continue
            }
            val beforePause = kept.getOrNull(kept.size - 2)
            if (previous?.surface == "、" && beforePause != null && beforePause.surface == t.surface &&
                t.pos in REPEATABLE_JA
            ) {
                kept.removeAt(kept.lastIndex)
                i++
                continue
            }
            if (t.surface == "、" && previous?.surface == "、") {
                i++
                continue
            }
            kept += t
            i++
        }
        while (kept.firstOrNull()?.surface == "、") kept.removeAt(0)
        val joined = kept.joinToString("") { it.surface }.replace("、。", "。")
        return joined.ifEmpty { text }
    }
}
