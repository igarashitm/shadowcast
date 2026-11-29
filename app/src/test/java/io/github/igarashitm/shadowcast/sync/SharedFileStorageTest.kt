package io.github.igarashitm.shadowcast.sync

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedFileStorageTest {
    private val feed = "https://example.com/feed.xml"
    private val e1 = EpisodeKey(feed, "guid-1")
    private val podcast = LocalPodcast("NewestFirst", AutoDownload(true, 3), null, subscribedAt = 100)

    private fun library(position: Long) = LocalState(mapOf(feed to podcast), mapOf(e1 to LocalEpisode(false, position)))

    /** The shared file as a provider might serve it: [cached] is what a read returns while set. */
    private class Provider {
        var content = ""
        var cached: String? = null
        val storage = SharedFileStorage(load = { cached ?: content }, save = { content = it })
    }

    /** A device syncing as the app does: read, stamp and merge, apply, write back. */
    private class Device(val id: String, val storage: SyncStorage) {
        var merged: SyncFile? = null
        var last: LocalState? = null

        suspend fun sync(local: LocalState, now: Long): SyncPlan {
            val others = storage.read().filter { it.device != id }
            val own = SyncMerge.stamp(merged, last, local, id, now)
            val result = SyncMerge.merge(listOf(own) + others, id, now)
                .copy(label = id, writes = (merged?.writes ?: 0) + 1)
            val plan = SyncMerge.plan(result, local)
            merged = result
            last = local.copy(
                episodes = local.episodes + plan.episodes.associate { c ->
                    c.key to local.episodes.getValue(c.key).copy(positionMs = c.positionMs ?: 0)
                },
            )
            storage.write(result)
            return plan
        }
    }

    @Test
    fun eachDeviceWritesItsOwnSectionOfTheFile() = runTest {
        val provider = Provider()
        val tablet = Device("tablet", provider.storage)
        val phone = Device("phone", provider.storage)
        tablet.sync(library(0), now = 1_000)
        phone.sync(library(0), now = 2_000)
        tablet.sync(library(30_000), now = 3_000)
        val sections = provider.storage.read()
        assertEquals(listOf("phone", "tablet"), sections.map { it.device })
        assertEquals(listOf(1L, 2L), sections.map { it.writes })
        assertEquals(listOf(EpisodeChange(e1, positionMs = 30_000)), phone.sync(library(0), now = 4_000).episodes)
    }

    @Test
    fun aStaleReadOnlyDelaysAChange() = runTest {
        val provider = Provider()
        val tablet = Device("tablet", provider.storage)
        val phone = Device("phone", provider.storage)
        tablet.sync(library(0), now = 1_000)
        phone.sync(library(0), now = 1_100)
        val before = provider.content

        tablet.sync(library(600_000), now = 2_000)
        provider.cached = before
        assertTrue("the phone missed it", phone.sync(library(0), now = 2_100).episodes.isEmpty())
        provider.content = provider.cached!!.let { stale ->
            SyncFormat.encodeShared(
                SyncFormat.decodeShared(stale).filter { it.device != "phone" } + requireNotNull(phone.merged),
            )
        }
        provider.cached = null
        assertEquals(
            "the tablet's section was overwritten with an old copy",
            0L,
            provider.storage.read().first { it.device == "tablet" }.episodes[e1]?.position?.value ?: 0L,
        )

        tablet.sync(library(600_000), now = 3_000)
        val plan = phone.sync(library(0), now = 3_100)
        assertEquals(listOf(EpisodeChange(e1, positionMs = 600_000)), plan.episodes)
    }

    @Test
    fun aNewEmptyFileHasNoSections() = runTest {
        assertTrue(SharedFileStorage(load = { "" }, save = {}).read().isEmpty())
    }

    @Test
    fun sectionsSeenNameTheDeviceItsCounterAndAge() {
        val seen = SectionSeen.of(
            listOf(SyncFile("abcdef", 1_000, "Pixel 8", 7), SyncFile("123456", 290_000, "Lenovo TB336FU", 12)),
            now = 300_000,
        )
        assertEquals(
            listOf("Lenovo TB336FU (1234) #12, 10 s old", "Pixel 8 (abcd) #7, 4 min old"),
            seen.map { it.describe() },
        )
    }
}
