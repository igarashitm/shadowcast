package io.github.igarashitm.shadowcast.dictionary

import java.io.File
import java.io.IOException
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import org.json.JSONObject

/**
 * A dictpack release's manifest (#50 updates): what each pack file is, so a download can be
 * checked against it. It's trusted only with a valid signature ([verify]).
 */
data class DictionaryManifest(val release: String, val created: String, val packs: List<Pack>) {
    data class Pack(
        val name: String,
        val file: String,
        val schema: Int,
        val bytes: Long,
        val sha256: String,
        val entries: Long,
        val sourceDate: String,
    )

    fun pack(name: String): Pack? = packs.firstOrNull { it.name == name }

    companion object {
        /** The manifest in [json], or null when it isn't one. */
        fun parse(json: String): DictionaryManifest? = runCatching {
            val o = JSONObject(json)
            val packs = o.getJSONArray("packs")
            DictionaryManifest(
                o.getString("release"),
                o.optString("created"),
                (0 until packs.length()).map { i ->
                    val p = packs.getJSONObject(i)
                    Pack(
                        p.getString("name"),
                        p.getString("file"),
                        p.getInt("schema"),
                        p.getLong("bytes"),
                        p.getString("sha256").lowercase(),
                        p.optLong("entries"),
                        p.optJSONObject("source")?.optString("date").orEmpty(),
                    )
                },
            ).takeIf { m -> m.packs.all { Regex("[0-9a-f]{64}").matches(it.sha256) && it.bytes > 0 } }
        }.getOrNull()

        /**
         * Whether [signature] (DER ECDSA, as `openssl dgst -sha256 -sign` writes it) is
         * [manifest]'s signature by the key whose X.509 SubjectPublicKeyInfo is [publicKeyBase64].
         * A blank key, a malformed key or signature, or a mismatch all fail: nothing unsigned is
         * ever trusted.
         */
        fun verify(manifest: ByteArray, signature: ByteArray, publicKeyBase64: String): Boolean {
            if (publicKeyBase64.isBlank()) return false
            return runCatching {
                val key = KeyFactory.getInstance(
                    "EC",
                ).generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(publicKeyBase64.trim())))
                Signature.getInstance("SHA256withECDSA").run {
                    initVerify(key)
                    update(manifest)
                    verify(signature)
                }
            }.getOrDefault(false)
        }
    }
}

/** The parts of GitHub's "latest release" answer the updater needs: the tag and the asset URLs by name. */
data class GitHubRelease(val tag: String, val assets: Map<String, String>) {
    companion object {
        fun parse(json: String): GitHubRelease? = runCatching {
            val o = JSONObject(json)
            val assets = o.getJSONArray("assets")
            GitHubRelease(
                o.getString("tag_name"),
                (0 until assets.length()).associate { i ->
                    val a = assets.getJSONObject(i)
                    a.getString("name") to a.getString("browser_download_url")
                },
            )
        }.getOrNull()
    }
}

/**
 * Which installed packs to update from a verified manifest (#50). JMdict's licence asks apps to
 * keep its data up to date (EDRDG licence, section 4), and Wiktionary keeps improving, so
 * installed packs follow dictpack's monthly releases. Only packs the user installed are updated,
 * only to a schema this app reads, and only when the file differs from the one installed.
 */
object DictionaryUpdates {
    /** Pack schemas this app can read: 1 (the first packs) and 2 (pronunciations, common words). */
    val SUPPORTED_SCHEMAS = 1..2

    /** What's installed: the release and download SHA-256 a pack came from (null for one loaded from a file). */
    data class Installed(val release: String?, val sha256: String?)

    fun plan(installed: Map<String, Installed>, manifest: DictionaryManifest): List<DictionaryManifest.Pack> =
        installed.mapNotNull { (id, current) ->
            manifest.pack(id)?.takeIf { it.schema in SUPPORTED_SCHEMAS && it.sha256 != current.sha256 }
        }
}

/**
 * Replaces [target] with [replacement] so a reader never sees half a file and a failure keeps the
 * old one: the old file is moved aside, the new one moved in, and only then is the old deleted;
 * if moving the new one in fails, the old one is put back.
 */
object PackSwap {
    fun replace(target: File, replacement: File) {
        val old = File(target.path + ".old")
        old.delete()
        val hadOld = target.exists() && target.renameTo(old)
        if (!replacement.renameTo(target)) {
            if (hadOld) old.renameTo(target)
            throw IOException("Couldn't move the new pack into place")
        }
        old.delete()
    }
}
