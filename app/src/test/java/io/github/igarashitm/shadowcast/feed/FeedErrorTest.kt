package io.github.igarashitm.shadowcast.feed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FeedErrorTest {
    @Test
    fun everyErrorSurvivesTheDatabase() {
        val errors = listOf(
            FeedError.Unreachable("feeds.example.com"),
            FeedError.HttpStatus(404),
            FeedError.TooLarge,
            FeedError.Interrupted,
            FeedError.NotAFeed,
            FeedError.NotOpml,
            FeedError.NotAnAddress,
            FeedError.NoFeed,
            FeedError.FileUnreadable,
        )
        for (error in errors) assertEquals(error, FeedError.decode(error.encode()))
    }

    @Test
    fun englishTextFromBeforeIsNotAnError() {
        assertNull(FeedError.decode("The server answered 404. The feed doesn't exist at this address. Check the URL."))
        assertNull(FeedError.decode("feed"))
        assertNull(FeedError.decode("feed:http:abc"))
        assertNull(FeedError.decode("feed:unreachable:"))
        assertNull(FeedError.decode("feed:not-a-feed:extra"))
        assertNull(FeedError.decode("feed:something-new"))
    }

    @Test
    fun theLogMessageNamesTheReason() {
        assertEquals("HttpStatus(code=503)", FeedException(FeedError.HttpStatus(503)).message)
    }
}
