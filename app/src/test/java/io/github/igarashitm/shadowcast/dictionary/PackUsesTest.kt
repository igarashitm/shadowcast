package io.github.igarashitm.shadowcast.dictionary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PackUsesTest {
    private val lookupLanguages = listOf("en", "ja", "ko", "zh", "es", "pt", "fr", "de", "vi")

    private fun use(id: String, content: List<String>, lookup: String) =
        PackUses.of(requireNotNull(DictionaryPacks.of(id)), lookupLanguages, content, lookup)

    @Test
    fun aBilingualPackIsForItsEpisodesLookedUpInItsTarget() {
        val enJa = use("en-ja", content = listOf("en"), lookup = "ja")
        assertEquals("en", enJa.episodes)
        assertEquals(listOf("ja"), enJa.lookups)
        assertFalse(enJa.translatedFallback)
        assertTrue(enJa.usedNow)
    }

    @Test
    fun aSameLanguagePackIsAlsoTheTranslatedFallback() {
        val enEn = use("en-en", content = listOf("en"), lookup = "en")
        assertEquals(listOf("en"), enEn.lookups)
        assertTrue(enEn.translatedFallback)
        assertTrue(enEn.usedNow)
        assertTrue("the fallback for Japanese lookups", use("en-en", listOf("en"), "ja").usedNow)
        assertTrue("the fallback for Korean lookups", use("en-en", listOf("en"), "ko").usedNow)
    }

    @Test
    fun aPackTheCurrentLanguagesDontReachIsNotUsed() {
        assertFalse("English episodes in English", use("en-ja", listOf("en"), "en").usedNow)
        assertFalse("no Japanese episodes", use("ja-en", listOf("en"), "en").usedNow)
        assertTrue(use("ja-en", listOf("en", "ja"), "en").usedNow)
        assertFalse("nothing subscribed yet", use("en-en", emptyList(), "en").usedNow)
    }
}
