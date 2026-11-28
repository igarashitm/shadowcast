package io.github.igarashitm.shadowcast.benchmark

import org.junit.Assert.assertEquals
import org.junit.Test

class BenchmarkSourcesTest {
    @Test
    fun episodesWithAReferenceComeFirst() {
        val ordered = BenchmarkSources.order(
            listOf(
                BenchmarkSource("1", "zebra talk", hasReference = false),
                BenchmarkSource("2", "Beta show", hasReference = true),
                BenchmarkSource("3", "alpha show", hasReference = true),
            ),
        )
        assertEquals(listOf("3", "2", "1"), ordered.map { it.id })
        assertEquals("alpha show (publisher transcript)", ordered.first().label)
        assertEquals("zebra talk", ordered.last().label)
    }
}
