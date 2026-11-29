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
 * (a document the user picked, which the Drive app or another provider moves between devices).
 * A write reads the file again right before replacing this device's section, so another device's
 * newer section is kept. If two devices write at the same moment, one section can be overwritten
 * with an older copy; its device still has the changes and writes them again on its next sync, so
 * that only delays them.
 */
class SharedFileStorage(private val load: suspend () -> String, private val save: suspend (String) -> Unit) :
    SyncStorage {
    override suspend fun read(): List<SyncFile> = SyncFormat.decodeShared(load())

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

        private fun age(ms: Long): String = when {
            ms < 60_000 -> "${ms / 1000} s"
            ms < 3_600_000 -> "${ms / 60_000} min"
            ms < 86_400_000 -> "${ms / 3_600_000} h"
            else -> "${ms / 86_400_000} d"
        }
    }
}
