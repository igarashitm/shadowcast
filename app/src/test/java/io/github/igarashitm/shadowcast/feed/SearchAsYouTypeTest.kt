package io.github.igarashitm.shadowcast.feed

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SearchAsYouTypeTest {
    @Test
    fun latinTextNeedsTwoCharacters() {
        assertNull(SearchAsYouType.queryFor("a"))
        assertNull(SearchAsYouType.queryFor("  a  "))
        assertEquals("ab", SearchAsYouType.queryFor(" ab "))
    }

    @Test
    fun oneCjkCharacterIsEnough() {
        assertEquals("猫", SearchAsYouType.queryFor("猫"))
        assertEquals("ね", SearchAsYouType.queryFor("ね"))
        assertEquals("뉴", SearchAsYouType.queryFor("뉴"))
    }

    @Test
    fun blankTextAndAddressesSearchNothing() {
        assertNull(SearchAsYouType.queryFor("   "))
        assertNull(SearchAsYouType.queryFor("feeds.example.com/podcast.xml"))
        assertNull(SearchAsYouType.queryFor("https://example.com/feed"))
        assertEquals("tech news", SearchAsYouType.queryFor("tech news"))
    }

    @Test
    fun noPartOfAPrivateFeedAddressIsSearchedOnceItStartsWithHttp() {
        val address = "https://members.example.com/feed?auth=a1b2c3"
        for (end in "http".length..address.length) {
            val typed = address.substring(0, end)
            assertNull(typed, SearchAsYouType.queryFor(typed))
        }
    }

    @Test
    fun aPastedAddressAndOneWithoutASchemeAreAddresses() {
        assertTrue(SearchAsYouType.looksLikeAddress("  https://example.com/feed.xml?token=x  "))
        assertTrue(SearchAsYouType.looksLikeAddress("example.com/feed"))
        assertTrue(SearchAsYouType.looksLikeAddress("example.co"))
        assertTrue(SearchAsYouType.looksLikeAddress("www."))
        assertTrue(SearchAsYouType.looksLikeAddress("feed:"))
        assertTrue(SearchAsYouType.looksLikeAddress("FEED://example.com"))
        assertTrue(SearchAsYouType.looksLikeAddress("Http"))
        assertTrue(SearchAsYouType.looksLikeAddress("podcasts/123"))
    }

    @Test
    fun searchWordsStillSearchAsYouType() {
        for (words in listOf("soft skills", "nhk", "Mr. Robot", "Mr.", "St. Louis radio", "99% invisible", "猫")) {
            assertFalse(words, SearchAsYouType.looksLikeAddress(words))
            assertEquals(words, SearchAsYouType.queryFor(words))
        }
        assertFalse(SearchAsYouType.looksLikeAddress("   "))
    }

    @Test
    fun onlyTheTextHalfASecondAfterTheLastKeystrokeIsSearched() = runTest {
        val typed = MutableSharedFlow<String>()
        val searched = mutableListOf<String>()
        val job = launch { SearchAsYouType.queries(typed).toList(searched) }
        runCurrent()

        for (text in listOf("t", "te", "tec", "tech")) {
            typed.emit(text)
            advanceTimeBy(200)
        }
        advanceTimeBy(SearchAsYouType.DEBOUNCE_MS)
        assertEquals(listOf("tech"), searched)

        typed.emit("tech ")
        advanceTimeBy(SearchAsYouType.DEBOUNCE_MS + 1)
        assertEquals("the same query isn't searched twice", listOf("tech"), searched)

        typed.emit("")
        advanceTimeBy(SearchAsYouType.DEBOUNCE_MS + 1)
        typed.emit("tech")
        advanceTimeBy(SearchAsYouType.DEBOUNCE_MS + 1)
        assertEquals("cleared and typed again", listOf("tech", "tech"), searched)

        typed.emit("example.com/feed.xml")
        advanceUntilIdle()
        assertEquals(listOf("tech", "tech"), searched)
        job.cancel()
    }
}
