package io.github.igarashitm.shadowcast.feed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WordCompletionTest {
    private val words = WordCompletion(
        listOf("software", "soft", "softly", "program", "progress", "programs", "prog", "news", "Kubernetes", "c++"),
    )

    @Test
    fun theLastWordGetsItsShortestCompletion() {
        assertEquals("software", words.complete("softw"))
        assertEquals("program", words.complete("progr"))
        assertEquals("tech software", words.complete("  tech softw "))
        assertEquals("kubernetes", words.complete("Kube"))
    }

    @Test
    fun tiesGoAlphabetically() {
        assertEquals("dull", WordCompletion(listOf("duly", "dull", "duller")).complete("du"))
    }

    @Test
    fun aCompleteWordIsNeverChanged() {
        assertNull(words.complete("soft"))
        assertNull(words.complete("news"))
        assertNull(words.complete("prog"))
    }

    @Test
    fun noCompletionShortWordsAndNonLettersGoAsTyped() {
        assertNull(words.complete("zzyx"))
        assertNull(words.complete("s"))
        assertNull(words.complete("softw2"))
        assertNull(words.complete("c+"))
        assertNull(words.complete(""))
    }

    @Test
    fun onlyLatinQueriesAreCompleted() {
        assertNull(WordCompletion(listOf("ソフトウェア")).complete("ソフト"))
        assertNull(words.complete("日本 softw"))
    }
}
