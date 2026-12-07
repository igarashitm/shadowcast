package io.github.igarashitm.shadowcast.sync

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedFileStorageTest {
    private val feed = "https://example.com/feed.xml"
    private val e1 = EpisodeKey(feed, "guid-1")
    private val a = EpisodeKey(feed, "episode-a")
    private val b = EpisodeKey(feed, "episode-b")
    private val podcast = LocalPodcast("NewestFirst", AutoDownload(true, 3), null, subscribedAt = 100)

    private fun library(position: Long) = LocalState(mapOf(feed to podcast), mapOf(e1 to LocalEpisode(false, position)))

    /** The shared file as a provider might serve it: [cached] is what a read returns while set. */
    private class Provider {
        var content = ""
        var cached: String? = null

        fun storage(device: String, seen: List<SyncFile> = emptyList()) =
            SharedFileStorage(device, load = { cached ?: content }, save = { content = it }, seen)

        fun sections() = SyncFormat.decodeShared(content)
    }

    /** A device syncing as the app does: read, stamp and merge, apply, write back. */
    private class Device(val id: String, val storage: SyncStorage) {
        var merged: SyncFile? = null
        var last: LocalState? = null

        suspend fun sync(local: LocalState, now: Long): SyncPlan {
            val sections = storage.read()
            val stored = sections.firstOrNull { it.device == id }
            val own = SyncMerge.stamp(merged, last, local, id, now)
            val result = SyncMerge.merge(listOf(own) + sections.filter { it.device != id }, id, now).copy(label = id)
            val plan = SyncMerge.plan(result, local)
            val write = SyncMerge.needsWrite(result, stored, now)
            merged = result.copy(writes = (merged?.writes ?: 0) + if (write) 1 else 0)
            last = local.copy(
                episodes = local.episodes + plan.episodes.associate { c ->
                    val e = local.episodes.getValue(c.key)
                    c.key to e.copy(played = c.played ?: e.played, positionMs = c.positionMs ?: e.positionMs)
                },
            )
            if (write) storage.write(requireNotNull(merged))
            return plan
        }
    }

    @Test
    fun eachDeviceWritesItsOwnSectionOfTheFile() = runTest {
        val provider = Provider()
        val tablet = Device("tablet", provider.storage("tablet"))
        val phone = Device("phone", provider.storage("phone"))
        tablet.sync(library(0), now = 1_000)
        phone.sync(library(0), now = 2_000)
        tablet.sync(library(30_000), now = 3_000)
        val sections = provider.sections()
        assertEquals(listOf("phone", "tablet"), sections.map { it.device })
        assertEquals(listOf(1L, 2L), sections.map { it.writes })
        assertEquals(listOf(EpisodeChange(e1, positionMs = 30_000)), phone.sync(library(0), now = 4_000).episodes)
    }

    @Test
    fun aStaleReadOnlyDelaysAChange() = runTest {
        val provider = Provider()
        val tablet = Device("tablet", provider.storage("tablet"))
        val phone = Device("phone", provider.storage("phone"))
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
            provider.sections().first { it.device == "tablet" }.episodes[e1]?.position?.value ?: 0L,
        )

        tablet.sync(library(600_000), now = 3_000)
        val plan = phone.sync(library(0), now = 3_100)
        assertEquals(listOf(EpisodeChange(e1, positionMs = 600_000)), plan.episodes)
    }

    private fun handOff(aPlayed: Boolean, bAt: Long, e1At: Long = 0) = LocalState(
        mapOf(feed to podcast),
        mapOf(a to LocalEpisode(aPlayed, 0), b to LocalEpisode(false, bAt), e1 to LocalEpisode(false, e1At)),
    )

    /**
     * The hand-off test of #70: the phone finished A and paused B; the tablet, served a copy of the
     * file from before that for a while, kept writing, which put the phone's old section back. The
     * phone's next sync writes its section again from what it merged, so the tablet still gets both.
     */
    @Test
    fun thePhonesStateSurvivesTheTabletWritingOverItWithAnOldCopy() = runTest {
        val provider = Provider()
        val phone = Device("phone", provider.storage("phone"))
        val tablet = Device("tablet", provider.storage("tablet"))
        phone.sync(handOff(aPlayed = false, bAt = 0), now = 1_000)
        tablet.sync(handOff(aPlayed = false, bAt = 0), now = 1_100)
        val old = provider.content

        phone.sync(handOff(aPlayed = true, bAt = 1_111_000), now = 10_000)
        provider.cached = old
        tablet.sync(handOff(aPlayed = false, bAt = 0, e1At = 5_000), now = 11_000)
        tablet.sync(handOff(aPlayed = false, bAt = 0, e1At = 8_000), now = 12_000)
        provider.cached = null
        assertNull(
            "the file has the phone's old section",
            provider.sections().first { it.device == "phone" }.episodes[a]?.played?.value?.takeIf { it },
        )

        phone.sync(handOff(aPlayed = true, bAt = 1_111_000), now = 13_000)
        assertEquals(
            "the phone wrote its section again",
            true,
            provider.sections().first { it.device == "phone" }.episodes[a]?.played?.value,
        )
        val plan = tablet.sync(handOff(aPlayed = false, bAt = 0, e1At = 8_000), now = 14_000)
        assertEquals(
            listOf(EpisodeChange(a, played = true), EpisodeChange(b, positionMs = 1_111_000)),
            plan.episodes.sortedBy { it.key.item },
        )
    }

    @Test
    fun aSectionSeenBeforeIsNeverWrittenBackOlder() = runTest {
        val provider = Provider()
        val phone = Device("phone", provider.storage("phone"))
        val tabletStorage = provider.storage("tablet")
        val tablet = Device("tablet", tabletStorage)
        phone.sync(handOff(aPlayed = false, bAt = 0), now = 1_000)
        tablet.sync(handOff(aPlayed = false, bAt = 0), now = 1_100)
        val old = provider.content
        phone.sync(handOff(aPlayed = true, bAt = 1_111_000), now = 10_000)
        tablet.sync(handOff(aPlayed = true, bAt = 1_111_000), now = 11_000)

        provider.cached = old
        tablet.sync(handOff(aPlayed = true, bAt = 1_111_000, e1At = 5_000), now = 12_000)
        assertEquals(
            "the old copy was noticed",
            listOf(1L to 2L),
            tabletStorage.olderInFile.map { (stale, kept) -> stale.writes to kept.writes },
        )
        provider.cached = null
        val section = provider.sections().first { it.device == "phone" }
        assertEquals(2L, section.writes)
        assertEquals(true, section.episodes[a]?.played?.value)
    }

    @Test
    fun whatWasSeenCarriesOverToTheNextStorage() = runTest {
        val newer = SyncFile("phone", 2_000, writes = 7)
        val stale = SharedFileStorage(
            "tablet",
            load = { SyncFormat.encodeShared(listOf(SyncFile("phone", 1_000, writes = 3))) },
            save = {},
            seen = listOf(newer, SyncFile("tablet", 9_000, writes = 99)),
        )
        assertEquals(listOf(newer), stale.read())
        assertEquals("its own section comes from the file only", listOf(newer), stale.seen)
    }

    @Test
    fun aDeviceThatStartedCountingAgainIsTakenByItsTime() = runTest {
        val restarted = SyncFile("phone", 5_000, writes = 1)
        val storage = SharedFileStorage(
            "tablet",
            load = { SyncFormat.encodeShared(listOf(restarted)) },
            save = {},
            seen = listOf(SyncFile("phone", 1_000, writes = 40)),
        )
        assertEquals(listOf(restarted), storage.read())
    }

    @Test
    fun withNothingNewAStaleCopyIsNotWrittenBack() = runTest {
        val provider = Provider()
        val phone = Device("phone", provider.storage("phone"))
        val tablet = Device("tablet", provider.storage("tablet"))
        phone.sync(handOff(aPlayed = false, bAt = 0), now = 1_000)
        tablet.sync(handOff(aPlayed = false, bAt = 0), now = 1_100)
        val old = provider.content
        phone.sync(handOff(aPlayed = true, bAt = 1_111_000), now = 10_000)
        val current = provider.content

        provider.cached = old
        assertTrue(tablet.sync(handOff(aPlayed = false, bAt = 0), now = 11_000).isEmpty)
        assertEquals(current, provider.content)
    }

    @Test
    fun aNewEmptyFileHasNoSections() = runTest {
        assertTrue(SharedFileStorage("phone", load = { "" }, save = {}).read().isEmpty())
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
