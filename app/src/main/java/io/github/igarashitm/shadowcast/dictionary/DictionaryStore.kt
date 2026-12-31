package io.github.igarashitm.shadowcast.dictionary

import android.database.sqlite.SQLiteDatabase
import io.github.igarashitm.shadowcast.debug.DebugLog
import io.github.igarashitm.shadowcast.download.AudioDownloader
import io.github.igarashitm.shadowcast.lookup.DictionaryAnswer
import io.github.igarashitm.shadowcast.lookup.DictionaryResult
import io.github.igarashitm.shadowcast.lookup.DictionarySource
import io.github.igarashitm.shadowcast.lookup.LookupLanguage
import io.github.igarashitm.shadowcast.lookup.LookupRequest
import io.github.igarashitm.shadowcast.speaker.ModelFailure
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
import org.json.JSONObject

/**
 * The dictionary packs on the device (#50), one SQLite file per pack in [dir]: downloaded from
 * the pinned release asset and checked, or loaded from a file the user picked (for testing until
 * a release exists). Also the [DictionarySource] lookups use. Glue: reading is [SqlDictionaryPack],
 * finding is [DictionaryLookup], routing is [DictionaryRouting].
 */
class DictionaryStore(
    private val dir: File,
    private val downloader: AudioDownloader,
    /** A small file's bytes over HTTPS (release information, manifests); throws on failure. */
    private val fetch: suspend (String) -> ByteArray,
) : DictionarySource {
    private val _states = MutableStateFlow(DictionaryPacks.ALL.associate { it.id to stateOnDisk(it.id) })

    /** Each catalogue pack's state, by id. */
    val states: StateFlow<Map<String, ModelState>> = _states.asStateFlow()
    private val open = HashMap<String, Pair<SQLiteDatabase, DictionaryPack>>()
    private val installedFile = File(dir, "installed.json")
    private val _installedInfo = MutableStateFlow(readInstalled())

    /** Which release each installed pack came from, and when it was installed. */
    val installedInfo: StateFlow<Map<String, InstalledPack>> = _installedInfo.asStateFlow()

    /** An installed pack's origin: [release] and [sha256] of its download (null when loaded from a file). */
    data class InstalledPack(val release: String?, val sha256: String?, val installedAt: Long)

    fun installed(): Set<String> = DictionaryPacks.ALL.map { it.id }.filter { file(it).exists() }.toSet()

    /**
     * The entry from the first routed pack that has one ([DictionaryRouting.routes]): the bilingual
     * pack's, else the expression's own-language entry for translation, which comes first when only
     * it covers the whole selection ([DictionaryLookup.findIn]). A merged pack's entry is
     * credited to the sources of the entries the card shows.
     */
    override suspend fun find(request: LookupRequest): DictionaryResult? = withContext(Dispatchers.IO) {
        val routes = DictionaryRouting.routes(request.source.code, request.answer.code, installed())
        val (route, hit) = DictionaryLookup.findIn(routes, request.expression, request.source.code, request.forms) {
            pack(it.packId)
        } ?: return@withContext null
        val info = DictionaryPacks.of(route.packId)
        DictionaryResult(
            hit,
            LookupLanguage.of(info?.targetLanguage ?: request.answer.code),
            DictionaryAnswer.attribution(hit, info?.attribution.orEmpty()),
            info?.name.orEmpty(),
        )
    }

    override suspend fun lemmas(word: String, language: String): List<String> = withContext(Dispatchers.IO) {
        val key = DictionaryPack.key(word)
        installed().filter { DictionaryPacks.of(it)?.sourceLanguage == language }
            .flatMap { id -> pack(id)?.lemmas(key).orEmpty() }
            .distinct()
    }

    /**
     * Downloads [id]: from dictpack's newest release when its signed manifest checks out, else
     * from the pinned release; checks size and SHA-256 and unpacks it.
     */
    suspend fun download(id: String) {
        val info = DictionaryPacks.of(id) ?: return
        val latest = runCatching {
            latestManifest()
        }.onFailure { DebugLog.w(TAG, "No verified newer release", it) }.getOrNull()
        val newer = latest?.let { (release, manifest) ->
            manifest.pack(id)?.takeIf { it.schema in DictionaryUpdates.SUPPORTED_SCHEMAS }?.let { pack ->
                release.assets[pack.file]?.let { url -> Source(url, pack.bytes, pack.sha256, manifest.release) }
            }
        }
        val source = newer ?: info.url?.let { Source(it, info.bytes, info.sha256.orEmpty(), DictionaryPacks.RELEASE) }
            ?: throw IOException("${info.name} isn't published yet; load it from a file instead.")
        set(id, ModelState.Downloading(0, source.bytes))
        val compressed = File(dir, "$id.download")
        try {
            fetchPack(id, source, compressed)
        } catch (e: CancellationException) {
            set(id, stateOnDisk(id))
            throw e
        } catch (e: Exception) {
            DebugLog.w(TAG, "Downloading ${info.name} failed", e)
            set(
                id,
                ModelState.Failed(ModelFailure.Download(info.name, e.message.toString())),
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
            PackSwap.replace(file(id), temp)
            record(id, InstalledPack(null, null, System.currentTimeMillis()))
            set(id, stateOnDisk(id))
            DebugLog.i(TAG, "Loaded the $id dictionary pack from a file (${file(id).length() / 1_000_000} MB)")
            id
        } finally {
            temp.delete()
        }
    }

    /**
     * Updates installed packs to dictpack's newest release (#50): its manifest must carry a valid
     * signature by [DictionaryPacks.SIGNING_KEY], and each changed pack's download must match the
     * manifest's size and SHA-256 before it replaces the installed one ([PackSwap]). Any failure
     * keeps the installed pack and is logged. This follows JMdict's licence, which asks apps to
     * keep its data up to date (EDRDG licence, section 4). Returns the packs updated.
     */
    suspend fun update(): List<String> {
        val installed = _installedInfo.value.filterKeys { file(it).exists() }
            .mapValues { (_, p) -> DictionaryUpdates.Installed(p.release, p.sha256) }
        if (installed.isEmpty()) return emptyList()
        val (release, manifest) = try {
            latestManifest()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DebugLog.w(TAG, "Dictionary update check failed; keeping the installed packs", e)
            return emptyList()
        }
        val updated = mutableListOf<String>()
        for (pack in DictionaryUpdates.plan(installed, manifest)) {
            val url = release.assets[pack.file]
            if (url == null) {
                DebugLog.w(TAG, "Release ${manifest.release} has no ${pack.file}; keeping ${pack.name}")
                continue
            }
            val compressed = File(dir, "${pack.name}.download")
            try {
                fetchPack(pack.name, Source(url, pack.bytes, pack.sha256, manifest.release), compressed)
                updated += pack.name
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DebugLog.w(TAG, "Updating ${pack.name} to ${manifest.release} failed; keeping the installed pack", e)
                set(pack.name, stateOnDisk(pack.name))
            } finally {
                compressed.delete()
            }
        }
        DebugLog.i(
            TAG,
            "Dictionary update check: release ${manifest.release}, updated ${updated.ifEmpty {
                listOf("none")
            }}",
        )
        return updated
    }

    private data class Source(val url: String, val bytes: Long, val sha256: String, val release: String)

    /** The newest release and its manifest, which must carry a valid signature; throws otherwise. */
    private suspend fun latestManifest(): Pair<GitHubRelease, DictionaryManifest> {
        val release = GitHubRelease.parse(fetch(DictionaryPacks.LATEST_RELEASE_API).decodeToString())
            ?: throw IOException("unreadable release information")
        val manifestUrl = release.assets["manifest.json"] ?: throw IOException("release ${release.tag} has no manifest")
        val signatureUrl =
            release.assets["manifest.json.sig"] ?: throw IOException("release ${release.tag} is unsigned")
        val bytes = fetch(manifestUrl)
        if (!DictionaryManifest.verify(bytes, fetch(signatureUrl), DictionaryPacks.SIGNING_KEY)) {
            throw IOException("release ${release.tag}'s manifest signature isn't valid")
        }
        val manifest = DictionaryManifest.parse(bytes.decodeToString()) ?: throw IOException("unreadable manifest")
        return release to manifest
    }

    private suspend fun fetchPack(id: String, source: Source, compressed: File) {
        downloader.download(source.url, compressed, minFreeBytes = source.bytes * 4) { done, _ ->
            set(id, ModelState.Downloading(done, source.bytes))
        }
        val ok = compressed.length() == source.bytes &&
            withContext(Dispatchers.IO) { SpeakerModelStore.sha256(compressed) } == source.sha256
        if (!ok) throw IOException("the download is damaged (size or SHA-256 doesn't match)")
        withContext(Dispatchers.IO) { compressed.inputStream().use { install(id, GZIPInputStream(it.buffered())) } }
        record(id, InstalledPack(source.release, source.sha256, System.currentTimeMillis()))
    }

    fun delete(id: String) {
        close(id)
        file(id).delete()
        record(id, null)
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
        val schema = runCatching {
            SQLiteDatabase.openDatabase(temp.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                AndroidSqlRows(
                    db,
                ).query("SELECT value FROM meta WHERE key = 'schema'", emptyList()).firstOrNull()?.get("value")
            }
        }.getOrNull()?.toIntOrNull() ?: 1
        if (schema !in DictionaryUpdates.SUPPORTED_SCHEMAS) {
            temp.delete()
            throw IOException("the pack's schema $schema is newer than this app reads")
        }
        close(id)
        PackSwap.replace(file(id), temp)
        set(id, stateOnDisk(id))
        DebugLog.i(TAG, "Installed the $id dictionary pack (${file(id).length() / 1_000_000} MB)")
    }

    private fun readId(file: File): String? = runCatching {
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            AndroidSqlRows(db).query("SELECT value FROM meta WHERE key = 'id'", emptyList()).firstOrNull()?.get("value")
        }
    }.getOrNull()

    /** The installed pack [id]'s headwords, or null when it isn't installed. */
    suspend fun headwords(id: String): List<String>? = withContext(Dispatchers.IO) { pack(id)?.headwords() }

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

    @Synchronized
    private fun record(id: String, pack: InstalledPack?) {
        val next = if (pack == null) _installedInfo.value - id else _installedInfo.value + (id to pack)
        _installedInfo.value = next
        runCatching {
            dir.mkdirs()
            installedFile.writeText(
                JSONObject(
                    next.mapValues { (_, p) ->
                        JSONObject().put("release", p.release).put("sha256", p.sha256).put("installedAt", p.installedAt)
                    },
                ).toString(),
            )
        }.onFailure { DebugLog.w(TAG, "Couldn't save which dictionary releases are installed", it) }
    }

    private fun readInstalled(): Map<String, InstalledPack> = runCatching {
        val o = JSONObject(installedFile.readText())
        o.keys().asSequence().associateWith { id ->
            val p = o.getJSONObject(id)
            InstalledPack(
                p.optString("release").ifEmpty {
                    null
                },
                p.optString("sha256").ifEmpty { null },
                p.optLong("installedAt"),
            )
        }
    }.getOrDefault(emptyMap())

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
