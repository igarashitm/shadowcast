package io.github.igarashitm.shadowcast.language

import io.github.igarashitm.shadowcast.asr.AsrModels
import io.github.igarashitm.shadowcast.asr.Engine
import io.github.igarashitm.shadowcast.asr.EngineChoice
import io.github.igarashitm.shadowcast.asr.EngineDecision
import io.github.igarashitm.shadowcast.feed.TranscriptLink
import io.github.igarashitm.shadowcast.transcript.PublisherTranscript
import io.github.igarashitm.shadowcast.transcript.TextTranscript
import java.util.Locale
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguagesTest {
    @Test
    fun theUsersChoiceWinsThenTheFeedThenTheStudyLanguage() {
        assertEquals("ja", Languages.resolve("ja", null, "en-us", "en"))
        assertEquals("en", Languages.resolve(null, null, "en-US", "ja"))
        assertEquals("ja", Languages.resolve(null, null, "ja", "en"))
        assertEquals("ja", Languages.resolve(null, "ja-JP", null, "en"))
        assertEquals("en", Languages.resolve(null, null, null, "en"))
        assertEquals("ja", Languages.resolve(null, null, "", "ja"))
        assertEquals("en", Languages.resolve(null, null, null, ""))
    }

    @Test
    fun existingPodcastsKeepEnglish() {
        assertEquals("en", Languages.resolve(null, null, "en-gb", "en"))
        assertEquals("en", Languages.resolve(null, null, null, "en"))
    }

    @Test
    fun recognizerLocalesComeFromMlKitsTable() {
        assertEquals(Locale.forLanguageTag("en-US"), Languages.recognizerLocale("en"))
        assertEquals(Locale.forLanguageTag("ja-JP"), Languages.recognizerLocale("ja"))
        assertEquals(Locale.forLanguageTag("eo"), Languages.recognizerLocale("eo"))
        assertTrue(MlKitLocales.basic("ja"))
        assertTrue(MlKitLocales.advanced("ja"))
        assertFalse(MlKitLocales.basic("sv"))
        assertTrue(MlKitLocales.advanced("sv"))
        assertEquals("日本語", Languages.nativeName("ja"))
        assertEquals("English", Languages.nativeName("en"))
        assertEquals("Japanese", Languages.englishName("ja"))
        assertEquals("Japanese", Languages.displayName("ja", Locale.ENGLISH))
        assertEquals("日本語", Languages.displayName("ja", Locale.JAPANESE))
        assertEquals("英語", Languages.displayName("en", Locale.JAPANESE))
    }

    @Test
    fun englishOnlyFeaturesSwitchOffForJapanese() {
        assertTrue(LanguageFeatures.nameCorrection("en"))
        assertTrue("Japanese has its own matcher (#63)", LanguageFeatures.nameCorrection("ja"))
        assertFalse(LanguageFeatures.nameCorrection("ko"))
        assertTrue(LanguageFeatures.parakeet("en"))
        assertFalse(LanguageFeatures.parakeet("ja"))
        assertTrue(LanguageFeatures.geminiValidated("en"))
        assertFalse(LanguageFeatures.geminiValidated("ja"))
        assertFalse(LanguageFeatures.limited("en"))
        assertTrue(LanguageFeatures.limited("ja"))
        assertTrue(LanguageFeatures.nameCorrectionReason("ko").contains("Korean"))
    }

    @Test
    fun aJapaneseEpisodeNeverUsesParakeet() = runBlocking {
        val large = AsrModels.PARAKEET_LARGE
        assertEquals(EngineDecision.Advanced("ja"), EngineChoice.decide(Engine.AUTOMATIC, { it == "ja" }, large, "ja"))
        val basic = EngineChoice.decide(Engine.AUTOMATIC, { false }, large, "ja") as EngineDecision.Basic
        assertEquals("ja", basic.language)
        assertFalse(basic.offerModel)
        val chosenParakeet = EngineChoice.decide(Engine.PARAKEET, { false }, large, "ja") as EngineDecision.Basic
        assertTrue(chosenParakeet.reason, chosenParakeet.reason.startsWith("Parakeet only supports English"))
        assertEquals(EngineDecision.Advanced("ja"), EngineChoice.decide(Engine.PARAKEET, { true }, large, "ja"))
        assertTrue(
            EngineChoice.decide(Engine.ML_KIT_BASIC, {
                error("not asked")
            }, large, "ja") is EngineDecision.Basic,
        )
    }

    @Test
    fun aLanguageWithoutAnEngineSaysSo() = runBlocking {
        val none = EngineChoice.decide(Engine.AUTOMATIC, {
            false
        }, AsrModels.PARAKEET_LARGE, "sv") as EngineDecision.Unavailable
        assertEquals(EngineDecision.Unavailable("sv"), none)
        assertEquals(EngineDecision.Advanced("sv"), EngineChoice.decide(Engine.AUTOMATIC, { true }, null, "sv"))
        assertTrue(EngineChoice.decide(Engine.ML_KIT_BASIC, { true }, null, "sv") is EngineDecision.Unavailable)
        assertTrue(EngineChoice.decide(Engine.AUTOMATIC, { true }, null, "eo") is EngineDecision.Unavailable)
    }

    @Test
    fun publisherTranscriptsAreChosenInTheEpisodesLanguage() {
        val en = TranscriptLink("https://x/en.vtt", "text/vtt", "en-US", null)
        val ja = TranscriptLink("https://x/ja.vtt", "text/vtt", "ja", null)
        val unstated = TranscriptLink("https://x/any.html", "text/html", null, null)
        assertEquals(en, PublisherTranscript.choose(listOf(ja, en)))
        assertEquals(ja, PublisherTranscript.choose(listOf(en, ja), "ja"))
        assertNull(PublisherTranscript.choose(listOf(en), "ja"))
        assertEquals(unstated, TextTranscript.choose(listOf(unstated), "ja"))
        assertNull(TextTranscript.choose(listOf(TranscriptLink("https://x/en.html", "text/html", "en", null)), "ja"))
    }
}
