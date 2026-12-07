package io.github.igarashitm.shadowcast.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncMergeTest {
    private val feed = "https://example.com/feed.xml"
    private val e1 = EpisodeKey(feed, "guid-1")
    private val e2 = EpisodeKey(feed, "guid-2")
    private val e3 = EpisodeKey(feed, "guid-3")
    private val podcast = LocalPodcast("NewestFirst", AutoDownload(true, 3), null, subscribedAt = 100)

    private fun library(
        episodes: Map<EpisodeKey, LocalEpisode> = mapOf(e1 to LocalEpisode(false, 0), e2 to LocalEpisode(false, 0)),
        upNext: List<EpisodeKey> = emptyList(),
        podcasts: Map<String, LocalPodcast> = mapOf(feed to podcast),
    ) = LocalState(podcasts, episodes, upNext)

    /** A device: what it last merged and how its library looked right after. */
    private inner class Device(val id: String) {
        var merged: SyncFile? = null
        var last: LocalState? = null

        /** Syncs [local] with [others] at [now]; returns the plan, as if it was applied. */
        fun sync(local: LocalState, others: List<SyncFile>, now: Long, playing: EpisodeKey? = null): SyncPlan {
            val own = SyncMerge.stamp(merged, last, local, id, now)
            val result = SyncMerge.merge(listOf(own) + others, id, now)
            val plan = SyncMerge.plan(result, local, playing)
            merged = result
            last = applied(local, plan)
            return plan
        }

        val file: SyncFile get() = requireNotNull(merged)
    }

    private fun applied(local: LocalState, plan: SyncPlan): LocalState {
        val episodes = local.episodes.toMutableMap()
        for (change in plan.episodes) {
            val e = episodes.getValue(change.key)
            episodes[change.key] =
                e.copy(
                    played = change.played ?: e.played,
                    positionMs = change.positionMs ?: e.positionMs,
                    openedAt = if (change.opened != null) change.opened.value else e.openedAt,
                )
        }
        val podcasts = local.podcasts.toMutableMap()
        for (url in plan.unsubscribe) podcasts.remove(url)
        for (change in plan.podcasts) {
            val p = podcasts[change.feedUrl] ?: continue
            podcasts[change.feedUrl] = p.copy(
                sort = change.sort ?: p.sort,
                autoDownload = change.autoDownload ?: p.autoDownload,
                language = change.language?.let { it.value } ?: p.language,
            )
        }
        return LocalState(podcasts, episodes, plan.upNext ?: local.upNext)
    }

    @Test
    fun aPositionChangeOnOneDeviceReachesTheOther() {
        val tablet = Device("tablet")
        val phone = Device("phone")
        tablet.sync(library(), emptyList(), now = 1_000)
        phone.sync(library(), listOf(tablet.file), now = 1_100)

        val listened = library(episodes = mapOf(e1 to LocalEpisode(false, 600_000), e2 to LocalEpisode(false, 0)))
        assertTrue(tablet.sync(listened, listOf(phone.file), now = 2_000).isEmpty)
        val plan = phone.sync(library(), listOf(tablet.file), now = 3_000)
        assertEquals(listOf(EpisodeChange(e1, positionMs = 600_000)), plan.episodes)
        assertTrue("nothing goes back", tablet.sync(listened, listOf(phone.file), now = 4_000).isEmpty)
    }

    @Test
    fun changesMadeWhileOfflineMergeFieldByField() {
        val tablet = Device("tablet")
        val phone = Device("phone")
        tablet.sync(library(), emptyList(), now = 1_000)
        phone.sync(library(), listOf(tablet.file), now = 1_100)
        val synced = tablet.file

        val onTablet = library(episodes = mapOf(e1 to LocalEpisode(true, 0), e2 to LocalEpisode(false, 5_000)))
        tablet.sync(onTablet, listOf(phone.file), now = 2_000)
        val onPhone = library(episodes = mapOf(e1 to LocalEpisode(false, 0), e2 to LocalEpisode(false, 9_000)))
        phone.sync(onPhone, listOf(synced), now = 2_500)

        val tabletPlan = tablet.sync(onTablet, listOf(phone.file), now = 3_000)
        assertEquals(
            "the phone's later position wins",
            listOf(EpisodeChange(e2, positionMs = 9_000)),
            tabletPlan.episodes,
        )
        val phonePlan = phone.sync(onPhone, listOf(tablet.file), now = 3_100)
        assertEquals("the tablet's played mark survives", listOf(EpisodeChange(e1, played = true)), phonePlan.episodes)
    }

    @Test
    fun aDeviceWhoseClockIsBehindStillWinsWithTheLatestChange() {
        val fast = Device("a-fast")
        val slow = Device("b-slow")
        val moved = library(episodes = mapOf(e1 to LocalEpisode(false, 100_000), e2 to LocalEpisode(false, 0)))
        fast.sync(library(), emptyList(), now = 1_000)
        fast.sync(moved, emptyList(), now = 1_000_000)
        slow.sync(library(), listOf(fast.file), now = 10)
        val received = slow.last!!
        assertEquals(100_000L, received.episodes.getValue(e1).positionMs)

        val later = received.copy(episodes = received.episodes + (e1 to LocalEpisode(false, 200_000)))
        slow.sync(later, listOf(fast.file), now = 20)
        val position = slow.file.episodes.getValue(e1).position!!
        assertEquals(200_000L, position.value)
        assertTrue(position.at > 1_000_000)
        assertEquals(
            EpisodeChange(e1, positionMs = 200_000),
            fast.sync(moved, listOf(slow.file), now = 1_000_100).episodes.single(),
        )
    }

    @Test
    fun joiningASyncAdoptsNewerStateInsteadOfOverwritingIt() {
        val tablet = Device("tablet")
        val listened = library(
            episodes = mapOf(
                e1 to LocalEpisode(true, 0, playedAt = 5_000),
                e2 to LocalEpisode(false, 50_000, openedAt = 6_000),
            ),
        )
        tablet.sync(listened, emptyList(), now = 7_000)
        val phone = Device("phone")
        val stale = library(
            episodes = mapOf(
                e1 to LocalEpisode(false, 0),
                e2 to LocalEpisode(false, 10_000, openedAt = 2_000),
            ),
        )
        val plan = phone.sync(stale, listOf(tablet.file), now = 8_000)
        assertEquals(
            listOf(
                EpisodeChange(e1, played = true),
                EpisodeChange(e2, positionMs = 50_000, opened = Change(6_000L)),
            ),
            plan.episodes.sortedBy { it.key.item },
        )
    }

    @Test
    fun anUnsubscribeSpreadsAndALaterSubscribeWins() {
        val tablet = Device("tablet")
        val phone = Device("phone")
        tablet.sync(library(), emptyList(), now = 1_000)
        phone.sync(library(), listOf(tablet.file), now = 1_100)

        val none = LocalState()
        tablet.sync(none, listOf(phone.file), now = 2_000)
        assertFalse(tablet.file.podcasts.getValue(feed).subscribed.value)
        assertEquals(listOf(feed), phone.sync(library(), listOf(tablet.file), now = 3_000).unsubscribe)
        assertTrue(
            "a removal doesn't come back",
            tablet.sync(none, listOf(phone.file), now = 3_500).subscribe.isEmpty(),
        )

        phone.sync(library(), listOf(tablet.file), now = 4_000)
        assertEquals(listOf(feed), tablet.sync(none, listOf(phone.file), now = 5_000).subscribe)
    }

    @Test
    fun aFailedSubscribeIsRetriedRatherThanTurnedIntoAnUnsubscribe() {
        val tablet = Device("tablet")
        tablet.sync(library(), emptyList(), now = 1_000)
        val phone = Device("phone")
        assertEquals(listOf(feed), phone.sync(LocalState(), listOf(tablet.file), now = 1_100).subscribe)
        phone.last = LocalState()
        assertEquals(listOf(feed), phone.sync(LocalState(), listOf(tablet.file), now = 1_200).subscribe)
        assertTrue(phone.file.podcasts.getValue(feed).subscribed.value)
    }

    @Test
    fun podcastSettingsSyncAndANewPodcastsDefaultsClaimNothing() {
        val tablet = Device("tablet")
        val phone = Device("phone")
        tablet.sync(library(), emptyList(), now = 1_000)
        phone.sync(library(), listOf(tablet.file), now = 1_100)
        val changed = library(podcasts = mapOf(feed to podcast.copy(sort = "OldestFirst", language = "ja")))
        tablet.sync(changed, listOf(phone.file), now = 2_000)
        val plan = phone.sync(library(), listOf(tablet.file), now = 3_000)
        assertEquals(listOf(PodcastChange(feed, sort = "OldestFirst", language = Change("ja"))), plan.podcasts)

        val back = changed.copy(podcasts = mapOf(feed to podcast.copy(sort = "OldestFirst", language = null)))
        tablet.sync(back, listOf(phone.file), now = 4_000)
        assertEquals(
            "back to the feed's language",
            listOf(PodcastChange(feed, language = Change(null))),
            phone.sync(phone.last!!, listOf(tablet.file), now = 5_000).podcasts,
        )

        val other = "https://example.org/other.xml"
        val laptop = Device("laptop")
        laptop.sync(LocalState(), listOf(tablet.file), now = 6_000)
        val subscribedHere = LocalState(podcasts = mapOf(other to podcast.copy(subscribedAt = 6_500)))
        laptop.sync(subscribedHere, listOf(tablet.file), now = 7_000)
        assertEquals(0L, laptop.file.podcasts.getValue(other).sort!!.at)
        assertEquals(7_000L, laptop.file.podcasts.getValue(other).subscribed.at)
    }

    @Test
    fun anEpisodeNotHereYetWaitsForTheFeedRefresh() {
        val tablet = Device("tablet")
        val phone = Device("phone")
        val three = library(
            episodes = mapOf(
                e1 to LocalEpisode(false, 0),
                e2 to LocalEpisode(false, 0),
                e3 to LocalEpisode(true, 0, playedAt = 500),
            ),
            upNext = listOf(e3, e2),
        )
        tablet.sync(three, emptyList(), now = 1_000)
        val plan = phone.sync(library(), listOf(tablet.file), now = 2_000)
        assertTrue(plan.episodes.isEmpty())
        assertEquals(listOf(e2), plan.upNext)
        assertTrue("kept for later", e3 in phone.file.episodes)

        val refreshed = phone.last!!.copy(episodes = phone.last!!.episodes + (e3 to LocalEpisode(false, 0)))
        val later = phone.sync(refreshed, listOf(tablet.file), now = 3_000)
        assertEquals(listOf(EpisodeChange(e3, played = true)), later.episodes)
        assertEquals(listOf(e3, e2), later.upNext)
    }

    @Test
    fun thePlayingEpisodeKeepsItsPosition() {
        val tablet = Device("tablet")
        val phone = Device("phone")
        tablet.sync(library(), emptyList(), now = 1_000)
        phone.sync(library(), listOf(tablet.file), now = 1_100)
        tablet.sync(
            library(episodes = mapOf(e1 to LocalEpisode(true, 70_000), e2 to LocalEpisode(false, 0))),
            listOf(phone.file),
            now = 2_000,
        )
        assertEquals(
            listOf(EpisodeChange(e1, played = true)),
            phone.sync(library(), listOf(tablet.file), now = 3_000, playing = e1).episodes,
        )
    }

    private fun at(positionMs: Long) =
        library(episodes = mapOf(e1 to LocalEpisode(false, positionMs), e2 to LocalEpisode(false, 0)))

    @Test
    fun aPausedLoadedEpisodeMovesToWhereAnotherDeviceListenedSince() {
        val tablet = Device("tablet")
        val phone = Device("phone")
        tablet.sync(at(100_000), emptyList(), now = 1_000)
        phone.sync(at(100_000), listOf(tablet.file), now = 1_100)
        phone.sync(at(600_000), listOf(tablet.file), now = 2_000)

        val plan = tablet.sync(at(100_000), listOf(phone.file), now = 3_000, playing = null)
        assertEquals(listOf(EpisodeChange(e1, positionMs = 600_000)), plan.episodes)
    }

    @Test
    fun aPausedLoadedEpisodeKeepsItsPositionOverAnOlderOneFromAnotherDevice() {
        val tablet = Device("tablet")
        val phone = Device("phone")
        tablet.sync(at(100_000), emptyList(), now = 1_000)
        phone.sync(at(100_000), listOf(tablet.file), now = 1_100)
        phone.sync(at(600_000), listOf(tablet.file), now = 1_500)
        val stalePhone = phone.file
        tablet.sync(at(400_000), emptyList(), now = 2_000)

        assertTrue(tablet.sync(at(400_000), listOf(stalePhone), now = 3_000).isEmpty)
    }

    @Test
    fun aPauseHereAfterTheOtherDevicesChangeKeepsTheLocalPosition() {
        val tablet = Device("tablet")
        val phone = Device("phone")
        tablet.sync(at(100_000), emptyList(), now = 1_000)
        phone.sync(at(100_000), listOf(tablet.file), now = 1_100)
        phone.sync(at(600_000), listOf(tablet.file), now = 2_000)

        assertTrue(tablet.sync(at(400_000), listOf(phone.file), now = 3_000).isEmpty)
        assertEquals(400_000L, tablet.file.episodes.getValue(e1).position?.value)
    }

    @Test
    fun upNextFollowsTheLatestReorder() {
        val tablet = Device("tablet")
        val phone = Device("phone")
        tablet.sync(library(upNext = listOf(e1, e2)), emptyList(), now = 1_000)
        assertNull(phone.sync(library(upNext = listOf(e1, e2)), listOf(tablet.file), now = 1_100).upNext)
        phone.sync(library(upNext = listOf(e2, e1)), listOf(tablet.file), now = 2_000)
        assertEquals(
            listOf(e2, e1),
            tablet.sync(library(upNext = listOf(e1, e2)), listOf(phone.file), now = 3_000).upNext,
        )
    }

    @Test
    fun aDeviceThatStoppedSyncingIsLeftOut() {
        val old = SyncFile(
            "old",
            writtenAt = 0,
            episodes = mapOf(e1 to EpisodeRecord(position = Stamped(1L, 1, "old"))),
        )
        val now = SyncMerge.STALE_MS + 10
        assertTrue(SyncMerge.merge(listOf(old), "me", now).episodes.isEmpty())
        assertEquals(1, SyncMerge.merge(listOf(old), "old", now).episodes.size)
    }

    @Test
    fun tiesGoToTheLargerDeviceId() {
        val a = Stamped(1, 10, "a")
        val b = Stamped(2, 10, "b")
        assertEquals(b, newest(a, b))
        assertEquals(b, newest(b, a))
        assertEquals(a, newest(a, null))
    }

    @Test
    fun aFeedThatMovedKeepsPointingToItsNewAddress() {
        val moved = "https://new.example.com/feed.xml"
        val record = PodcastRecord(Stamped(true, 100, "a"), movedTo = moved)
        val previous = SyncFile("a", 100, podcasts = mapOf(feed to record))
        val last = library(podcasts = mapOf(moved to podcast))

        val own = SyncMerge.stamp(previous, last, last, "a", 200)

        assertEquals("not turned into an unsubscribe", record, own.podcasts.getValue(feed))
        assertTrue(own.podcasts.getValue(moved).subscribed.value)
    }

    @Test
    fun anEpisodeThisDeviceNoLongerHasKeepsItsMarkForTheOthers() {
        val played = EpisodeRecord(Stamped(true, 100, "b"), Stamped(1_000L, 100, "b"))
        val previous = SyncFile("a", 100, episodes = mapOf(e3 to played))

        val own = SyncMerge.stamp(previous, library(), library(), "a", 200)

        assertEquals(played, own.episodes.getValue(e3))
    }

    @Test
    fun anEpisodeOpenedElsewhereJoinsRecentAtThatTime() {
        val tablet = Device("tablet")
        val phone = Device("phone")
        tablet.sync(library(), emptyList(), now = 1_000)
        phone.sync(library(), listOf(tablet.file), now = 1_100)

        val opened = library(
            episodes = mapOf(
                e1 to LocalEpisode(false, 0),
                e2 to LocalEpisode(false, 9_000, openedAt = 1_500),
            ),
        )
        phone.sync(opened, listOf(tablet.file), now = 2_000)
        val plan = tablet.sync(library(), listOf(phone.file), now = 3_000)
        assertEquals(listOf(EpisodeChange(e2, positionMs = 9_000, opened = Change(1_500L))), plan.episodes)
    }

    @Test
    fun theLaterOpenWinsWhereverItHappened() {
        val tablet = Device("tablet")
        val phone = Device("phone")
        val atTablet = library(episodes = mapOf(e1 to LocalEpisode(false, 0, openedAt = 4_000)))
        val atPhone = library(episodes = mapOf(e1 to LocalEpisode(false, 0, openedAt = 2_000)))
        tablet.sync(atTablet, emptyList(), now = 1_000)
        phone.sync(atPhone, emptyList(), now = 1_000)
        assertEquals(
            "a stamp is the open's own time, not the sync's",
            listOf(EpisodeChange(e1, opened = Change(4_000L))),
            phone.sync(atPhone, listOf(tablet.file), now = 9_000).episodes,
        )
        assertTrue(tablet.sync(atTablet, listOf(phone.file), now = 9_500).isEmpty)
    }

    @Test
    fun removingFromRecentSpreadsAndIsNotUndoneByAnOlderOpen() {
        val tablet = Device("tablet")
        val phone = Device("phone")
        val inRecent = library(episodes = mapOf(e1 to LocalEpisode(false, 0, openedAt = 1_000)))
        tablet.sync(inRecent, emptyList(), now = 2_000)
        phone.sync(inRecent, listOf(tablet.file), now = 2_100)

        val removed = library(episodes = mapOf(e1 to LocalEpisode(false, 0)))
        assertTrue(phone.sync(removed, listOf(tablet.file), now = 3_000).isEmpty)
        assertEquals(
            "the removal reaches the tablet",
            listOf(EpisodeChange(e1, opened = Change(null))),
            tablet.sync(inRecent, listOf(phone.file), now = 3_100).episodes,
        )
        assertTrue(
            "and the tablet's older open doesn't bring it back",
            phone.sync(removed, listOf(tablet.file), now = 3_200).isEmpty,
        )
        assertNull(phone.file.episodes.getValue(e1).opened?.value)

        val reopened = library(episodes = mapOf(e1 to LocalEpisode(false, 0, openedAt = 5_000)))
        tablet.sync(reopened, listOf(phone.file), now = 5_100)
        assertEquals(
            "a later open brings it back",
            listOf(EpisodeChange(e1, opened = Change(5_000L))),
            phone.sync(removed, listOf(tablet.file), now = 5_200).episodes,
        )
    }

    @Test
    fun aSectionIsWrittenOnlyWhenItChangedOrIsADayOld() {
        val tablet = Device("tablet")
        tablet.sync(library(episodes = mapOf(e1 to LocalEpisode(false, 9_000))), emptyList(), now = 1_000)
        val stored = tablet.file
        assertTrue("nothing stored yet", SyncMerge.needsWrite(stored, null, now = 1_000))
        assertFalse(
            "written at another time, same content",
            SyncMerge.needsWrite(stored.copy(writtenAt = 2_000), stored, 2_000),
        )
        val moved = stored.copy(
            episodes = mapOf(e1 to EpisodeRecord(position = Stamped(12_000L, 2_000, "tablet"))),
        )
        assertTrue("a change", SyncMerge.needsWrite(moved, stored, now = 2_000))
        assertTrue("restores a section overwritten with an old copy", SyncMerge.needsWrite(stored, moved, now = 2_000))
        assertTrue("a day later", SyncMerge.needsWrite(stored, stored, now = 1_000 + SyncMerge.REWRITE_MS))
    }
}
