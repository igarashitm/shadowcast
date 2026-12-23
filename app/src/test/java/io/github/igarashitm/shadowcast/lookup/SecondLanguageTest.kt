package io.github.igarashitm.shadowcast.lookup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Which language the second "Ask Gemini" button asks in (#89): the issue's table, and the edges. */
class SecondLanguageTest {
    private fun second(episode: String, lookup: String, vararg preferred: String) =
        SecondLanguage.of(preferred.toList(), lookup, episode)?.code

    @Test
    fun theFirstPreferredLanguageThatIsNeitherTheLookupsNorTheEpisodesIsOffered() {
        assertEquals("ja", second("en", "en", "en-US", "ja-JP"))
        assertNull(second("en", "ja", "ja-JP"))
        assertNull(second("en", "fr", "fr-FR"))
        assertEquals("fr", second("en", "en", "en-US", "fr-FR"))
        assertNull(second("en", "en", "en-US"))
        assertNull(second("ja", "en", "en-US", "ja-JP"))
        assertEquals("in the user's order", "fr", second("en", "en", "fr-FR", "ja-JP"))
    }

    @Test
    fun regionsAndScriptsAreNotOtherLanguages() {
        assertNull(second("en-US", "en", "en-GB", "en-AU"))
        assertNull(second("en", "zh", "zh-Hant-TW", "zh-Hans-CN"))
        assertNull("no languages at all", second("en", "en", "und", ""))
    }

    @Test
    fun aLanguageLookupsCannotBeShownInIsStillOffered() {
        val italian = checkNotNull(SecondLanguage.of(listOf("it-IT"), "en", "en"))
        assertEquals("Italian", italian.englishName)
        assertEquals("Ask Gemini in Italian", SecondLanguage.label(italian))
    }

    @Test
    fun theLabelNamesTheLanguage() {
        assertEquals("日本語で聞く", SecondLanguage.label(LookupLanguage.JAPANESE))
        assertEquals("Ask Gemini in French", SecondLanguage.label(LookupLanguage.of("fr")))
    }
}
