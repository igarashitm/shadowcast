package io.github.igarashitm.shadowcast.transcript

import io.github.igarashitm.shadowcast.audio.Phrase
import io.github.igarashitm.shadowcast.debug.Logger
import io.github.igarashitm.shadowcast.speaker.EmbeddingPacer
import io.github.igarashitm.shadowcast.speaker.SpeakerEmbedder
import io.github.igarashitm.shadowcast.speaker.SpeakerLabeling
import io.github.igarashitm.shadowcast.speaker.SpeakerTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SegmentFinisherTest {
    private class Lines : Logger {
        val lines = mutableListOf<String>()

        override fun i(message: String) {
            lines += message
        }

        override fun w(message: String, error: Throwable?) {
            lines += "W $message"
        }
    }

    private fun phrase(start: Long) = Phrase(start, start + 4_000, start, start + 4_000, ShortArray(64_000))

    private fun segment(index: Int, start: Long) =
        TranscriptSegment(index, start, start + 4_000, listOf(TranscriptWord(index, "hi", start, index)))

    @Test
    fun phrasesGetSpeakersAndTheirVoicesAreRecordedWhileEmbeddingsWaitUnderLoad() {
        val log = Lines()
        var now = 0L
        var fail = false
        val embedder = object : SpeakerEmbedder {
            override fun embed(samples: ShortArray): FloatArray {
                now += 4_000
                if (fail) error("model broke")
                return floatArrayOf(1f, 0f)
            }

            override fun close() = Unit
        }
        val labeling = SpeakerLabeling(embedder, SpeakerTracker(), EmbeddingPacer(window = 1, probeEvery = 2))
        val finisher = SegmentFinisher(null, labeling, log, clock = { now })

        val first = finisher.finish(phrase(0), segment(0, 0), recognitionMs = 500)
        assertEquals("Speaker 1", first.speaker)
        assertTrue(log.lines.any { it.contains("deferred to after transcription") })

        val second = finisher.finish(phrase(4_000), segment(1, 4_000), recognitionMs = 500)
        assertEquals("deferred phrases keep the previous speaker", "Speaker 1", second.speaker)
        assertTrue(log.lines.any { it.endsWith("(embedding deferred)") })

        fail = true
        finisher.finish(phrase(8_000), segment(2, 8_000), recognitionMs = 500)
        assertTrue(log.lines.any { it.startsWith("W Speaker embedding failed") })

        val voices = labeling.takeVoices()
        assertEquals(listOf(0, 1, 2), voices.map { it.segmentIndex })
        assertNull(voices[1].embedding)
        assertTrue(labeling.takeVoices().isEmpty())

        val silent = TranscriptSegment(3, 0, 1, emptyList())
        assertEquals(silent, finisher.finish(phrase(12_000), silent))
    }
}
