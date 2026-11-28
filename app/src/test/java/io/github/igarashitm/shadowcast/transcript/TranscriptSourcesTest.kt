package io.github.igarashitm.shadowcast.transcript

import io.github.igarashitm.shadowcast.transcript.TranscriptSource.DEVICE
import io.github.igarashitm.shadowcast.transcript.TranscriptSource.PUBLISHER
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TranscriptSourcesTest {
    private val now = 1_000_000L

    private fun facts(
        linked: Boolean = true,
        untimed: Boolean = false,
        ready: Boolean = false,
        retryAt: Long? = null,
        choice: TranscriptSource? = null,
    ) = SourceFacts(linked, untimed, ready, retryAt, choice)

    @Test
    fun aSavedPublisherTranscriptIsShownByDefault() {
        assertEquals(
            SourceDecision(PUBLISHER, loadPublisher = false, timingPublisher = false),
            TranscriptSources.decide(facts(ready = true), now),
        )
        assertEquals(listOf(PUBLISHER, DEVICE), TranscriptSources.available(facts(ready = true)))
    }

    @Test
    fun aLinkedTimedTranscriptIsLoaded() {
        assertEquals(
            SourceDecision(PUBLISHER, loadPublisher = true, timingPublisher = false),
            TranscriptSources.decide(facts(), now),
        )
    }

    @Test
    fun theUsersChoiceWins() {
        assertEquals(DEVICE, TranscriptSources.decide(facts(ready = true, choice = DEVICE), now).show)
        assertEquals(PUBLISHER, TranscriptSources.decide(facts(ready = true, choice = PUBLISHER), now).show)
    }

    @Test
    fun withoutAPublisherTranscriptItIsOnDevice() {
        assertEquals(
            SourceDecision(DEVICE, loadPublisher = false, timingPublisher = false),
            TranscriptSources.decide(facts(linked = false), now),
        )
        assertEquals(listOf(DEVICE), TranscriptSources.available(facts(linked = false)))
        assertEquals(DEVICE, TranscriptSources.decide(facts(linked = false, choice = PUBLISHER), now).show)
    }

    @Test
    fun aFailedLoadWaitsBeforeTryingAgain() {
        val waiting = TranscriptSources.decide(facts(retryAt = now + 1), now)
        assertEquals(SourceDecision(DEVICE, loadPublisher = false, timingPublisher = false), waiting)
        assertEquals(
            SourceDecision(PUBLISHER, loadPublisher = true, timingPublisher = false),
            TranscriptSources.decide(facts(retryAt = now), now),
        )
    }

    @Test
    fun anUntimedTranscriptShowsTheOnDeviceOneUntilItIsTimed() {
        assertEquals(
            SourceDecision(DEVICE, loadPublisher = true, timingPublisher = true),
            TranscriptSources.decide(facts(untimed = true), now),
        )
        assertEquals(
            SourceDecision(DEVICE, loadPublisher = false, timingPublisher = true),
            TranscriptSources.decide(
                facts(
                    untimed = true,
                    retryAt =
                        now + 1,
                ),
                now,
            ),
        )
        assertEquals(PUBLISHER, TranscriptSources.decide(facts(untimed = true, ready = true), now).show)
    }

    @Test
    fun keysRoundTrip() {
        assertEquals(PUBLISHER, TranscriptSource.of("publisher"))
        assertEquals(DEVICE, TranscriptSource.of(DEVICE.key))
        assertNull(TranscriptSource.of(null))
        assertNull(TranscriptSource.of("other"))
    }

    @Test
    fun timedOnDeviceTranscriptsAreNotSyncedAgain() {
        assertEquals(true, PublisherTranscript.isTimedByPublisher("Publisher (WebVTT)"))
        assertEquals(false, PublisherTranscript.isTimedByPublisher(PublisherTranscript.TIMED_ON_DEVICE))
        assertEquals(false, PublisherTranscript.isTimedByPublisher("ML Kit Basic"))
    }
}
