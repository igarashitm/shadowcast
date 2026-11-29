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
import org.junit.Assert.assertNull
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
