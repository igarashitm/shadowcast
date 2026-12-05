package io.github.igarashitm.shadowcast.transcript

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SavedSyncTest {
    private val raw = listOf(0L, 10_000L, 20_000L).mapIndexed { i, start ->
        TranscriptSegment(i, start, start + 5_000, listOf(TranscriptWord(i, "w$i", start, i)))
    }
    private val publisher = "Publisher (WebVTT)"
    private val ad = TimeMap(listOf(TimeMap.Piece(0, 0), TimeMap.Piece(10_000, 30_000)), listOf(AdSpan(10_000, 40_000)))
    private var keyAsked = 0

    private suspend fun view(
        alignment: StoredAlignment?,
        engine: String? = publisher,
        key: String? = "file-1",
        hasAudio: Boolean = true,
        durationMs: Long = 60_000,
    ) = SavedSync.view(engine, alignment?.let(AlignmentCodec::encode), raw, durationMs, hasAudio) {
        keyAsked++
        key
    }

    @Test
    fun aSyncForThisFileIsShownInAudioTime() = runTest {
        val view = view(StoredAlignment("file-1", ad))
        assertTrue(view is SavedSync.View.Synced)
        assertEquals(listOf(0L, 40_000L, 50_000L), view.segments.map { it.startMs })
    }

    @Test
    fun aSyncForAnotherDownloadIsSyncedAgain() = runTest {
        assertEquals(SavedSync.View.NeedsSync(raw), view(StoredAlignment("file-0", ad)))
        assertEquals(
            "an unreadable file",
            SavedSync.View.NeedsSync(raw),
            view(StoredAlignment("file-1", ad), key = null),
        )
        assertEquals("never synced", SavedSync.View.NeedsSync(raw), view(null))
    }

    @Test
    fun aSyncThatNoLongerFitsIsDroppedAndSaysWhy() = runTest {
        val view = view(StoredAlignment("file-1", ad), durationMs = 20_000)
        assertTrue(view is SavedSync.View.NeedsSync)
        assertEquals("an end after the audio", (view as SavedSync.View.NeedsSync).discarded)
        assertEquals(raw, view.segments)
    }

    @Test
    fun aFailedSyncOfThisFileStaysFailed() = runTest {
        assertEquals(SavedSync.View.Failed(raw), view(StoredAlignment("file-1", null, failure = "no speech")))
    }

    @Test
    fun transcriptsWithoutPublisherTimesAreShownAsTheyAre() = runTest {
        assertEquals(SavedSync.View.AsIs(raw, null), view(StoredAlignment("file-1", ad), engine = "Parakeet"))
        assertEquals(
            "not downloaded",
            SavedSync.View.AsIs(raw, null),
            view(StoredAlignment("file-1", ad), hasAudio = false),
        )
        assertEquals("the file isn't read for them", 0, keyAsked)
    }

    @Test
    fun aTranscriptTimedOnTheDeviceKeepsOnlyItsAds() = runTest {
        val view = view(StoredAlignment("file-1", ad), engine = PublisherTranscript.TIMED_ON_DEVICE)
        assertTrue(view is SavedSync.View.AsIs)
        assertEquals(raw, view.segments)
        assertEquals(ad.ads, (view as SavedSync.View.AsIs).map?.ads)
        assertNull(
            SavedSync.view(PublisherTranscript.TIMED_ON_DEVICE, null, raw, 60_000, true) {
                "k"
            }.let { (it as SavedSync.View.AsIs).map },
        )
    }
}
