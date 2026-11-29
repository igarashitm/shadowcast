package io.github.igarashitm.shadowcast.dictionary

import android.database.sqlite.SQLiteDatabase
import io.github.igarashitm.shadowcast.debug.DebugLog
import io.github.igarashitm.shadowcast.download.AudioDownloader
import io.github.igarashitm.shadowcast.lookup.DictionaryResult
import io.github.igarashitm.shadowcast.lookup.DictionarySource
import io.github.igarashitm.shadowcast.lookup.LookupLanguage
import io.github.igarashitm.shadowcast.lookup.LookupRequest
import io.github.igarashitm.shadowcast.speaker.ModelState
import io.github.igarashitm.shadowcast.speaker.SpeakerModelStore
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/**
 * The dictionary packs on the device (#50), one SQLite file per pack in [dir]: downloaded from
 * the pinned release asset and checked, or loaded from a file the user picked (for testing until
 * a release exists). Also the [DictionarySource] lookups use. Glue: reading is [SqlDictionaryPack],
 * finding is [DictionaryLookup], routing is [DictionaryRouting].
 */
class DictionaryStore(private val dir: File, private val downloader: AudioDownloader) : DictionarySource {
    private val _states = MutableStateFlow(DictionaryPacks.ALL.associate { it.id to stateOnDisk(it.id) })

    /** Each catalogue pack's state, by id. */
    val states: StateFlow<Map<String, ModelState>> = _states.asStateFlow()
    private val open = HashMap<String, Pair<SQLiteDatabase, DictionaryPack>>()

    fun installed(): Set<String> = DictionaryPacks.ALL.map { it.id }.filter { file(it).exists() }.toSet()

    override suspend fun find(request: LookupRequest): DictionaryResult? = withContext(Dispatchers.IO) {
        val route =
            DictionaryRouting.route(request.source.code, request.answer.code, installed()) ?: return@withContext null
        val pack = pack(route.packId) ?: return@withContext null
        val info = DictionaryPacks.of(route.packId)
        val hit =
            DictionaryLookup.find(pack, request.expression, request.source.code, request.forms)
                ?: return@withContext null
        DictionaryResult(
            hit,
            LookupLanguage.of(info?.targetLanguage ?: request.answer.code),
            info?.attribution.orEmpty(),
        )
    }

    /** Downloads [id]'s pinned pack, checks its size and SHA-256, and unpacks it. */
    suspend fun download(id: String) {
        val info = DictionaryPacks.of(id) ?: return
        val url = info.url ?: throw IOException("${info.name} isn't published yet; load it from a file instead.")
        set(id, ModelState.Downloading(0, info.bytes))
        val compressed = File(dir, "$id.download")
        try {
            downloader.download(url, compressed, minFreeBytes = info.bytes * 4) { done, _ ->
                set(id, ModelState.Downloading(done, info.bytes))
            }
            val ok = compressed.length() == info.bytes &&
                withContext(Dispatchers.IO) { SpeakerModelStore.sha256(compressed) } == info.sha256
            if (!ok) throw IOException("the download is damaged (size or SHA-256 doesn't match)")
            withContext(Dispatchers.IO) { compressed.inputStream().use { install(id, GZIPInputStream(it.buffered())) } }
        } catch (e: CancellationException) {
            set(id, stateOnDisk(id))
            throw e
        } catch (e: Exception) {
            DebugLog.w(TAG, "Downloading ${info.name} failed", e)
            set(
                id,
                ModelState.Failed(
                    "Couldn't download ${info.name} (${e.message}). Check your connection and free space, then try again.",
                ),
            )
        } finally {
            compressed.delete()
        }
    }

    /**
     * Installs a pack from [input] (plain SQLite or gzipped), taking its id from the pack's own
     * metadata; returns that id. Throws when it isn't a Shadowcast dictionary pack.
     */
    suspend fun load(input: InputStream): String = withContext(Dispatchers.IO) {
        val temp = File(dir, "import.tmp").also { dir.mkdirs() }
        try {
            val buffered = input.buffered()
            buffered.mark(2)
            val gzipped = buffered.read() == 0x1F && buffered.read() == 0x8B
            buffered.reset()
            temp.outputStream().use { out -> (if (gzipped) GZIPInputStream(buffered) else buffered).copyTo(out) }
            val id = readId(temp) ?: throw IOException("This file isn't a dictionary pack")
            if (DictionaryPacks.of(id) == null) throw IOException("Unknown dictionary pack \"$id\"")
            close(id)
            if (!temp.renameTo(file(id))) throw IOException("Couldn't store the pack")
            set(id, stateOnDisk(id))
            DebugLog.i(TAG, "Loaded the $id dictionary pack from a file (${file(id).length() / 1_000_000} MB)")
            id
        } finally {
            temp.delete()
        }
    }

    fun delete(id: String) {
        close(id)
        file(id).delete()
        set(id, ModelState.Missing)
        DebugLog.i(TAG, "Deleted the $id dictionary pack")
    }

    private fun install(id: String, input: InputStream) {
        val temp = File(dir, "$id.tmp")
        temp.outputStream().use { input.copyTo(it) }
        if (readId(temp) != id) {
            temp.delete()
            throw IOException("the pack's contents don't match its name")
        }
        close(id)
        temp.renameTo(file(id))
        set(id, stateOnDisk(id))
        DebugLog.i(TAG, "Installed the $id dictionary pack (${file(id).length() / 1_000_000} MB)")
    }

    private fun readId(file: File): String? = runCatching {
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            AndroidSqlRows(db).query("SELECT value FROM meta WHERE key = 'id'", emptyList()).firstOrNull()?.get("value")
        }
    }.getOrNull()

    @Synchronized
    private fun pack(id: String): DictionaryPack? {
        open[id]?.let { return it.second }
        val file = file(id).takeIf { it.exists() } ?: return null
        val db = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY)
        val pack = SqlDictionaryPack(AndroidSqlRows(db))
        open[id] = db to pack
        return pack
    }

    @Synchronized
    private fun close(id: String) {
        open.remove(id)?.first?.close()
    }

    private fun file(id: String) = File(dir, "$id.sqlite")

    private fun stateOnDisk(id: String): ModelState =
        file(id).takeIf { it.exists() }?.let { ModelState.Ready(it) } ?: ModelState.Missing

    private fun set(id: String, state: ModelState) = _states.update { it + (id to state) }

    private companion object {
        const val TAG = "Dictionary"
    }
}

/** [SqlRows] over Android's SQLite. */
class AndroidSqlRows(private val db: SQLiteDatabase) : SqlRows {
    override fun query(sql: String, args: List<String>): List<Map<String, String?>> =
        db.rawQuery(sql, args.toTypedArray()).use { cursor ->
            val names = cursor.columnNames
            val out = ArrayList<Map<String, String?>>()
            while (cursor.moveToNext()) out += names.withIndex().associate { (i, name) -> name to cursor.getString(i) }
            out
        }
}
