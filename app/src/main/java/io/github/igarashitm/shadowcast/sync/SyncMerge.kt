package io.github.igarashitm.shadowcast.sync

/**
 * The sync algorithm (#70), with no storage or network: each device stamps its own changes
 * ([stamp]), merges every device's file field by field with the newest stamp winning ([merge]),
 * and works out what to change locally ([plan]).
 *
 * A change is found by comparing the library with how it was after the previous sync, so only
 * what the user did here since then is claimed as new; a value this device merely received keeps
 * the stamp it came with. A local change is stamped at least one millisecond after the value it
 * replaces, so a device whose clock is behind still wins with what the user did last. On a
 * device's first sync, values are dated by what the database knows (when the episode was played,
 * last opened, the podcast subscribed), or as oldest, so joining a sync adopts the newer state of
 * the other devices rather than overwriting it.
 */
object SyncMerge {
    /** Files not written for this long are left out of the merge: a device that stopped syncing. */
    const val STALE_MS = 180L * 24 * 60 * 60 * 1000

    /**
     * This device's file: [previous] (the last merge) with the changes from [last] (the library
     * right after the last sync, or null before the first) to [local] stamped as [device]'s at [now].
     */
    fun stamp(previous: SyncFile?, last: LocalState?, local: LocalState, device: String, now: Long): SyncFile {
        val claim = Claimer(device, now, firstSync = last == null)
        val podcasts = HashMap<String, PodcastRecord>()
        for (url in previous?.podcasts.orEmpty().keys + local.podcasts.keys) {
            val record = previous?.podcasts?.get(url)
            val here = local.podcasts[url]
            val before = last?.podcasts?.get(url)
            if (here == null && record?.movedTo != null) {
                podcasts[url] = record
                continue
            }
            val subscribed = claim(record?.subscribed, here != null, before != null, firstAt = here?.subscribedAt ?: 0)
            podcasts[url] = if (here == null) {
                (record ?: PodcastRecord(subscribed)).copy(subscribed = subscribed)
            } else {
                PodcastRecord(
                    subscribed = subscribed,
                    sort = claim(record?.sort, here.sort, before?.sort, known = before != null),
                    autoDownload = claim(
                        record?.autoDownload,
                        here.autoDownload,
                        before?.autoDownload,
                        known = before != null,
                    ),
                    language = claim(record?.language, here.language, before?.language, known = before != null),
                    movedTo = record?.movedTo,
                )
            }
        }
        val episodes = HashMap<EpisodeKey, EpisodeRecord>()
        for (key in previous?.episodes.orEmpty().keys + local.episodes.keys) {
            val record = previous?.episodes?.get(key)
            val here = local.episodes[key]
            if (here == null) {
                record?.let { episodes[key] = it }
                continue
            }
            if (record == null && !here.played && here.positionMs <= 0 && here.openedAt == null) continue
            val before = last?.episodes?.get(key) ?: DEFAULT_EPISODE
            episodes[key] = EpisodeRecord(
                played = claim(record?.played, here.played, before.played, firstAt = here.playedAt ?: 0),
                position = claim(record?.position, here.positionMs, before.positionMs, firstAt = here.openedAt ?: 0),
                opened = opened(record?.opened, here.openedAt, before.openedAt, device, now),
            )
        }
        val upNext = if (previous?.upNext == null && local.upNext.isEmpty()) {
            null
        } else {
            claim(previous?.upNext, local.upNext, last?.upNext)
        }
        return SyncFile(device, now, podcasts = podcasts, episodes = episodes, upNext = upNext)
    }

    /**
     * Every field's newest value across [files] (this device's own among them), as [device]'s file
     * at [now]. Files of devices that haven't synced for [STALE_MS] are left out, except [device]'s.
     */
    fun merge(files: List<SyncFile>, device: String, now: Long): SyncFile {
        val current = files.filter { it.device == device || now - it.writtenAt <= STALE_MS }
        val podcasts = HashMap<String, PodcastRecord>()
        val episodes = HashMap<EpisodeKey, EpisodeRecord>()
        var upNext: Stamped<List<EpisodeKey>>? = null
        for (file in current) {
            for ((url, record) in file.podcasts) {
                val other = podcasts[url]
                podcasts[url] = if (other == null) {
                    record
                } else {
                    PodcastRecord(
                        subscribed = newest(other.subscribed, record.subscribed) ?: record.subscribed,
                        sort = newest(other.sort, record.sort),
                        autoDownload = newest(other.autoDownload, record.autoDownload),
                        language = newest(other.language, record.language),
                        movedTo = other.movedTo ?: record.movedTo,
                    )
                }
            }
            for ((key, record) in file.episodes) {
                val other = episodes[key]
                episodes[key] = if (other == null) {
                    record
                } else {
                    EpisodeRecord(
                        newest(other.played, record.played),
                        newest(other.position, record.position),
                        newest(other.opened, record.opened),
                    )
                }
            }
            upNext = newest(upNext, file.upNext)
        }
        return SyncFile(device, now, podcasts = podcasts, episodes = episodes, upNext = upNext)
    }

    /** A section unchanged this long is written again anyway, so its age shows the device still syncs. */
    const val REWRITE_MS = 24L * 60 * 60 * 1000

    /**
     * Whether [own], this device's merged section, has to be written over [stored], its section as
     * the file has it (null when missing). Only when something in it changed, or it is a day old:
     * each write also puts back the other devices' sections as this device read them, and the
     * storage app may have served an old copy, so a write with nothing new can only lose (#70).
     * Comparing with what the file has, not with the last write, also restores a section another
     * device overwrote with an old copy.
     */
    fun needsWrite(own: SyncFile, stored: SyncFile?, now: Long): Boolean = stored == null ||
        stored.podcasts != own.podcasts ||
        stored.episodes != own.episodes ||
        stored.upNext != own.upNext ||
        stored.label != own.label ||
        now - stored.writtenAt >= REWRITE_MS

    /**
     * What to change in [local] to match [merged]. The episode [playing] here keeps its position,
     * so a sync never makes playing audio jump. A paused one takes a newer position like any other
     * episode: it's the one the user switches devices with, and the newer stamp means they listened
     * on elsewhere since (#70). Up Next takes the merged order of the episodes this device has; the
     * others wait until a feed refresh brings them in.
     */
    fun plan(merged: SyncFile, local: LocalState, playing: EpisodeKey? = null): SyncPlan {
        val subscribe = mutableListOf<String>()
        val unsubscribe = mutableListOf<String>()
        val settings = mutableListOf<PodcastChange>()
        for ((url, record) in merged.podcasts) {
            val here = local.podcasts[url]
            if (!record.subscribed.value) {
                if (here != null) unsubscribe += url
                continue
            }
            if (record.movedTo != null && here == null) continue
            if (here == null) subscribe += url
            val change = PodcastChange(
                url,
                sort = record.sort?.value?.takeIf { it != here?.sort },
                autoDownload = record.autoDownload?.value?.takeIf { it != here?.autoDownload },
                language = record.language?.takeIf {
                    here == null || it.value != here.language
                }?.let { Change(it.value) },
            )
            if (change.sort != null || change.autoDownload != null || change.language != null) settings += change
        }
        val episodes = mutableListOf<EpisodeChange>()
        for ((key, record) in merged.episodes) {
            val here = local.episodes[key] ?: continue
            val played = record.played?.value?.takeIf { it != here.played }
            val position = record.position?.value?.takeIf { it != here.positionMs && key != playing }
            val opened = record.opened?.takeIf { it.value != here.openedAt }?.let { Change(it.value) }
            if (played != null || position != null || opened != null) {
                episodes += EpisodeChange(key, played, position, opened)
            }
        }
        val order = merged.upNext?.value?.filter { it in local.episodes }
        return SyncPlan(subscribe, unsubscribe, settings, episodes, order?.takeIf { it != local.upNext })
    }

    private val DEFAULT_EPISODE = LocalEpisode(played = false, positionMs = 0)

    /**
     * The Recent time: an open here is stamped at its own time ([value]), so of two opens the
     * later one wins wherever it happened, and an episode opened on another device appears in this
     * one's Recent at that time. Removing it from Recent ([value] gone since the last sync,
     * [before]) is stamped now, so it spreads and beats every open before it, while a later open
     * anywhere brings it back. A stamp newer than the local value (a removal or open received but
     * not applied yet) stays.
     */
    private fun opened(previous: Stamped<Long?>?, value: Long?, before: Long?, device: String, now: Long) = when {
        value != null -> previous?.takeIf { it.value == value || it.at > value } ?: Stamped(value, value, device)
        before != null && previous?.value != null -> Stamped(null, maxOf(now, previous.at + 1), device)
        before != null && previous == null -> Stamped(null, now, device)
        else -> previous
    }

    /** Stamps a field: the previous stamp while the value is unchanged, a new one when it changed here. */
    private class Claimer(private val device: String, private val now: Long, private val firstSync: Boolean) {
        /**
         * [value] now, [before] right after the last sync, if [known] then: a podcast new here has
         * no earlier settings, so its defaults claim nothing.
         */
        operator fun <T> invoke(
            previous: Stamped<T>?,
            value: T,
            before: T?,
            firstAt: Long = 0,
            known: Boolean = true,
        ): Stamped<T> {
            if (previous != null && previous.value == value) return previous
            val changed = !firstSync && known && before != value
            return when {
                changed -> Stamped(value, maxOf(now, (previous?.at ?: 0) + 1), device)
                previous != null && !firstSync -> previous
                else -> newest(previous, Stamped(value, firstAt, device)) ?: Stamped(value, firstAt, device)
            }
        }
    }
}

/** A value to set, where null itself is a value (a podcast language back to the feed's). */
data class Change<out T>(val value: T)

data class PodcastChange(
    val feedUrl: String,
    val sort: String? = null,
    val autoDownload: AutoDownload? = null,
    val language: Change<String?>? = null,
)

/** [opened] sets the Recent time, or removes the episode from Recent with null. */
data class EpisodeChange(
    val key: EpisodeKey,
    val played: Boolean? = null,
    val positionMs: Long? = null,
    val opened: Change<Long?>? = null,
)

/** What a sync changes in the local library; empty when it is in step. */
data class SyncPlan(
    val subscribe: List<String> = emptyList(),
    val unsubscribe: List<String> = emptyList(),
    val podcasts: List<PodcastChange> = emptyList(),
    val episodes: List<EpisodeChange> = emptyList(),
    val upNext: List<EpisodeKey>? = null,
) {
    val isEmpty: Boolean
        get() = subscribe.isEmpty() && unsubscribe.isEmpty() && podcasts.isEmpty() && episodes.isEmpty() &&
            upNext == null
}
