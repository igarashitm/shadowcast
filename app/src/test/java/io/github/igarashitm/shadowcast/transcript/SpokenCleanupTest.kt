package io.github.igarashitm.shadowcast.transcript

import org.junit.Assert.assertEquals
import org.junit.Test

/** Synthetic spoken sentences, written for the test. */
class SpokenCleanupTest {
    private fun clean(text: String) = SpokenCleanup.forTranslation(text, "en")

    @Test
    fun hesitationSoundsGoWithTheirCommas() {
        assertEquals("The plan is simple.", clean("So, um, the plan is simple."))
        assertEquals("It was big.", clean("It was uh big."))
        assertEquals("I think we should go.", clean("Erm, I think we should go."))
        assertEquals("Let me check.", clean("Hmm, let me check."))
    }

    @Test
    fun setOffDiscourseMarkersAreDropped() {
        assertEquals("It's hard to explain.", clean("It's, you know, hard to explain."))
        assertEquals("It's fine.", clean("I mean, it's fine."))
        assertEquals("Do you see it?", clean("Do you see it, you know?"))
        assertEquals("It's the best one.", clean("It's, basically, the best one."))
        assertEquals("We left early.", clean("Actually, we left early."))
        assertEquals("We left early.", clean("So, we left early."))
        assertEquals("That's the idea.", clean("Well, that's the idea."))
    }

    @Test
    fun likeAsAFillerOrQuotativeIsCleaned() {
        assertEquals("It was huge.", clean("It was, like, huge."))
        assertEquals("I don't know.", clean("Like, I don't know."))
        assertEquals("It takes about 20 minutes.", clean("It takes like 20 minutes."))
        assertEquals("We waited about two hours.", clean("We waited like two hours."))
        assertEquals("And I said, no way.", clean("And I was like, no way."))
        assertEquals("She said “really?”", clean("She's like “really?”"))
    }

    @Test
    fun hedgesBeforeAnAdjectiveOrVerbAreDropped() {
        assertEquals("It's weird.", clean("It's kind of weird."))
        assertEquals("I want to go.", clean("I sort of want to go."))
    }

    @Test
    fun wordsSaidTwiceAreSaidOnce() {
        assertEquals("I think it works.", clean("I I think it works."))
        assertEquals("Open the door.", clean("Open the the door."))
    }

    @Test
    fun meaningCarryingUsesSurvive() {
        for (
        sentence in listOf(
            "I like it.",
            "It looks like rain.",
            "What's it like there?",
            "What kind of music do you play?",
            "It's a kind of music from Brazil.",
            "Speak slowly so that they understand.",
            "Well done, everyone.",
            "I mean it.",
            "Things like apples and pears.",
            "She's like her mother.",
            "I like two of them.",
            "You know what I mean?",
            "I know that that is true.",
            "So it begins.",
            "Actually it was fine.",
        )
        ) {
            assertEquals(sentence, clean(sentence))
        }
    }

    private fun ja(text: String) = SpokenCleanup.forTranslation(text, "ja")

    @Test
    fun japaneseFillersAreDropped() {
        assertEquals("そうですね。", ja("えー、あの、そうですね。"))
        assertEquals("明日行きます。", ja("えっと、明日行きます。"))
        assertEquals("難しいです。", ja("うーん、難しいです。"))
        assertEquals("すごかった。", ja("なんか、すごかった。"))
        assertEquals("いいと思います。", ja("まあ、いいと思います。"))
    }

    @Test
    fun japaneseRepeatsAreSaidOnce() {
        assertEquals("私は行きます。", ja("私、私は行きます。"))
    }

    @Test
    fun japaneseMeaningCarryingWordsSurvive() {
        for (sentence in listOf("あの人は先生です。", "その時、雨が降った。", "なんか食べたい。", "いい天気ですね。", "そうだよね。", "まあまあです。")) {
            assertEquals(sentence, ja(sentence))
        }
    }

    @Test
    fun otherLanguagesAreLeftAlone() {
        assertEquals("Bueno, pues, vale.", SpokenCleanup.forTranslation("Bueno, pues, vale.", "es"))
    }
}
