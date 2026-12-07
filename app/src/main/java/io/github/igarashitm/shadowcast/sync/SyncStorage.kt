package io.github.igarashitm.shadowcast.sync

/**
 * Where the devices' sync data lives (#70). Each device reads everyone's part and writes only its
 * own. Two backends are planned: one shared file the user picks ([SharedFileStorage], no network
 * code in the app) and, if hand-offs through it turn out too slow, a file per device in Drive's
 * app data folder.
 */
interface SyncStorage {
    /** Every device's part as stored now. */
    suspend fun read(): List<SyncFile>

    /** Stores [own], this device's part; the other devices' parts stay as stored. */
    suspend fun write(own: SyncFile)
}

/**
 * One shared file with a section per device, read and written whole through [load] and [save]
 * (a document the user picked, which the Drive app or another provider moves between devices), as
 * [device].
 *
 * A write reads the file again right before replacing this device's section, so another device's
 * newer section is kept. The storage app can still serve an old copy for a while (the Drive
 * provider did for over 15 minutes in a hand-off test), and writing it back would put the other
 * devices' old sections into the file. So another device's section is never replaced with one it
 * wrote earlier than a section already [seen]: what this device saw before (kept between syncs by
 * the caller) wins over an older copy, and [olderInFile] tells what the last read found older.
 * That stops a stale read rolling sections back, but not a write landing on a newer file than the
 * one read: if two devices write at the same moment one section can still be overwritten with an
 * older copy; its device still has the changes and writes them again on its next sync, so that
 * only delays them.
 */
class SharedFileStorage(
    private val device: String,
    private val load: suspend () -> String,
    private val save: suspend (String) -> Unit,
    seen: List<SyncFile> = emptyList(),
) : SyncStorage {
    private val newest = seen.filter { it.device != device }.associateByTo(HashMap()) { it.device }

    /** The other devices' newest sections seen so far, to pass as `seen` next time. */
    val seen: List<SyncFile> get() = newest.values.sortedBy { it.device }

    /** Sections the last read found older than one seen before (which was used instead), with that one. */
    var olderInFile: List<Pair<SyncFile, SyncFile>> = emptyList()
        private set

    override suspend fun read(): List<SyncFile> {
        val stored = SyncFormat.decodeShared(load())
        val older = mutableListOf<Pair<SyncFile, SyncFile>>()
        for (section in stored) {
            if (section.device == device) continue
            val known = newest[section.device]
            if (known == null || section.writtenAt >= known.writtenAt) {
                newest[section.device] = section
            } else {
                older += section to known
            }
        }
        olderInFile = older
        return listOfNotNull(stored.firstOrNull { it.device == device }) + seen
    }

    override suspend fun write(own: SyncFile) {
        val others = read().filter { it.device != own.device }
        save(SyncFormat.encodeShared(others + own))
    }
}

/** What a read saw of one device's part, for the freshness checks at hand-off. */
data class SectionSeen(val device: String, val label: String, val writes: Long, val ageMs: Long) {
    /** E.g. "Lenovo TB336FU (3f2a) #12, 4 min old". */
    fun describe(): String = "${label.ifEmpty { "?" }} (${device.take(4)}) #$writes, ${age(ageMs)} old"

    companion object {
        fun of(files: List<SyncFile>, now: Long): List<SectionSeen> = files
            .sortedByDescending { it.writtenAt }
            .map { SectionSeen(it.device, it.label, it.writes, (now - it.writtenAt).coerceAtLeast(0)) }

        /** E.g. "4 min", for the debug log. */
        fun age(ms: Long): String = when {
            ms < 60_000 -> "${ms / 1000} s"
            ms < 3_600_000 -> "${ms / 60_000} min"
            ms < 86_400_000 -> "${ms / 3_600_000} h"
            else -> "${ms / 86_400_000} d"
        }
    }
}
