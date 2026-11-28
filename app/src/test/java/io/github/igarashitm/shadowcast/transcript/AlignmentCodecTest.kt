package io.github.igarashitm.shadowcast.transcript

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AlignmentCodecTest {
    @Test
    fun mapsAndFailuresRoundTrip() {
        val map =
            TimeMap(
                listOf(TimeMap.Piece(0, 60_000), TimeMap.Piece(600_000, 150_000)),
                listOf(AdSpan(0, 60_000), AdSpan(660_000, 750_000)),
            )
        val synced = StoredAlignment("1234:abcd", map)
        val failed = StoredAlignment("1234:abcd", null, "none of 3 samples matched the transcript")

        assertEquals(synced, AlignmentCodec.decode(AlignmentCodec.encode(synced)))
        assertEquals(failed, AlignmentCodec.decode(AlignmentCodec.encode(failed)))
    }

    @Test
    fun unreadableDataMeansSyncingAgain() {
        assertNull(AlignmentCodec.decode(null))
        assertNull(AlignmentCodec.decode("not json"))
        assertNull(AlignmentCodec.decode("{}"))
    }
}
