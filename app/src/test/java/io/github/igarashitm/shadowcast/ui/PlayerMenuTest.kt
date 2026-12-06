package io.github.igarashitm.shadowcast.ui

import io.github.igarashitm.shadowcast.data.Episode
import io.github.igarashitm.shadowcast.transcript.TranscriptSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the player's ⋮ menu offers: the file language, the transcript source switch and re-transcribing. */
class PlayerMenuTest {
    private val episode = Episode("e", null, "Episode", 60_000)
    private val both = listOf(TranscriptSource.DEVICE, TranscriptSource.PUBLISHER)

    @Test
    fun anEpisodeWithoutAPublisherTranscriptOffersOnlyReTranscribing() {
        val menu = PlayerMenu.of(PlayerState(episode = episode))
        assertNull(menu.sourceSwitch)
        assertTrue(menu.retranscribe)
        assertFalse(menu.language)
    }

    @Test
    fun theLanguageIsOfferedForAnOpenedFileOnly() {
        assertTrue(PlayerMenu.of(PlayerState(episode = episode, isFile = true)).language)
    }

    @Test
    fun theDevicesTranscriptSwitchesToThePublishers() {
        val menu = PlayerMenu.of(PlayerState(episode = episode, sources = both))
        assertEquals(
            PlayerMenu.SourceSwitch(TranscriptSource.PUBLISHER, PlayerMenu.Label.ShowPublisher),
            menu.sourceSwitch,
        )
    }

    @Test
    fun thePublishersSwitchesBackShowingOrStartingTheDevicesOwn() {
        val publisher = PlayerState(episode = episode, sources = both, source = TranscriptSource.PUBLISHER)
        assertEquals(
            PlayerMenu.SourceSwitch(TranscriptSource.DEVICE, PlayerMenu.Label.TranscribeOnDevice),
            PlayerMenu.of(publisher).sourceSwitch,
        )
        assertFalse("nothing to re-transcribe", PlayerMenu.of(publisher).retranscribe)
        val transcribed = publisher.copy(episode = episode.copy(transcribedMs = 5_000))
        assertEquals(PlayerMenu.Label.ShowDevice, PlayerMenu.of(transcribed).sourceSwitch?.label)
    }

    @Test
    fun withoutARecognizerTheDeviceIsOfferedOnlyWhenItAlreadyTranscribed() {
        val publisher = PlayerState(
            episode = episode,
            sources = both,
            source = TranscriptSource.PUBLISHER,
            sync = SyncState.TextOnly,
        )
        assertNull(PlayerMenu.of(publisher).sourceSwitch)
        assertNull(PlayerMenu.of(publisher.copy(sync = SyncState.PublisherTimings)).sourceSwitch)
        val transcribed = publisher.copy(episode = episode.copy(transcribedMs = 5_000))
        assertEquals(PlayerMenu.Label.ShowDevice, PlayerMenu.of(transcribed).sourceSwitch?.label)
    }
}
