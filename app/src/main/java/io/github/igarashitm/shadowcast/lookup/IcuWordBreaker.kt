package io.github.igarashitm.shadowcast.lookup

import android.icu.text.BreakIterator
import android.icu.util.ULocale

/** [WordBreaker] backed by the framework's ICU word iterator, which segments Japanese and Chinese by dictionary. */
object IcuWordBreaker : WordBreaker {
    override fun words(text: String, language: String): List<IntRange> {
        val iterator = BreakIterator.getWordInstance(ULocale.forLanguageTag(language))
        iterator.setText(text)
        val words = mutableListOf<IntRange>()
        var start = iterator.first()
        var end = iterator.next()
        while (end != BreakIterator.DONE) {
            if (iterator.ruleStatus != BreakIterator.WORD_NONE) words += start until end
            start = end
            end = iterator.next()
        }
        return words
    }
}
