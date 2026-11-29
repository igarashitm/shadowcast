package io.github.igarashitm.shadowcast.dictionary

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DictionaryUpdatesTest {
    private val dir = File("src/test/resources/dictionary/updates")
    private val manifestBytes = File(dir, "manifest.json").readBytes()
    private val signature = File(dir, "manifest.json.sig").readBytes()
    private val publicKey = File(dir, "test-public-key.b64").readText()

    @Test
    fun aSignedManifestIsTrustedAndNothingElse() {
        assertTrue(DictionaryManifest.verify(manifestBytes, signature, publicKey))
        val tampered = String(manifestBytes).replace("56500000", "56500001").toByteArray()
        assertFalse(DictionaryManifest.verify(tampered, signature, publicKey))
        assertFalse(DictionaryManifest.verify(manifestBytes, signature.copyOf(signature.size - 1), publicKey))
        assertFalse("a placeholder key trusts nothing", DictionaryManifest.verify(manifestBytes, signature, ""))
        assertFalse(DictionaryManifest.verify(manifestBytes, signature, "not base64!"))
        assertFalse(DictionaryManifest.verify(manifestBytes, ByteArray(0), publicKey))
    }

    @Test
    fun manifestsAreRead() {
        val manifest = requireNotNull(DictionaryManifest.parse(String(manifestBytes)))
        assertEquals("v2026.12.03", manifest.release)
        assertEquals(listOf("en-en", "ja-ja", "ja-en"), manifest.packs.map { it.name })
        val en = requireNotNull(manifest.pack("en-en"))
        assertEquals(2, en.schema)
        assertEquals(56_500_000L, en.bytes)
        assertEquals("Sun, 30 Nov 2026 23:09:26 GMT", en.sourceDate)
        assertNull(manifest.pack("xx-yy"))
        assertNull(DictionaryManifest.parse("{}"))
        val badSha = """{"release":"v1","packs":[{"name":"en-en","file":"f","schema":2,"bytes":1,"sha256":"short"}]}"""
        assertNull(DictionaryManifest.parse(badSha))
    }

    @Test
    fun onlyInstalledReadableChangedPacksUpdate() {
        val manifest = requireNotNull(DictionaryManifest.parse(String(manifestBytes)))
        val installed = mapOf(
            "en-en" to DictionaryUpdates.Installed("v2026.11.28", EN_SHA),
            "ja-ja" to DictionaryUpdates.Installed("v2026.11.28", JA_SHA),
            "ja-en" to DictionaryUpdates.Installed(null, null),
        )
        val updates = DictionaryUpdates.plan(installed, manifest).map { it.name }
        assertEquals("ja-ja is the same file; ja-en needs a newer app (schema 3)", listOf("en-en"), updates)
        assertTrue(DictionaryUpdates.plan(emptyMap(), manifest).isEmpty())
    }

    @Test
    fun releasesAreReadFromGitHub() {
        val json = """{"tag_name":"v2026.12.03","assets":[""" +
            """{"name":"manifest.json","browser_download_url":"https://github.com/x/manifest.json"},""" +
            """{"name":"manifest.json.sig","browser_download_url":"https://github.com/x/manifest.json.sig"}]}"""
        val release = requireNotNull(GitHubRelease.parse(json))
        assertEquals("v2026.12.03", release.tag)
        assertEquals("https://github.com/x/manifest.json.sig", release.assets["manifest.json.sig"])
        assertNull(GitHubRelease.parse("""{"message":"Not Found"}"""))
    }

    @Test
    fun aSwapKeepsTheOldPackWhenItFails() {
        val folder = Files.createTempDirectory("packs").toFile()
        try {
            val target = File(folder, "en-en.sqlite").apply { writeText("old") }
            val replacement = File(folder, "en-en.tmp").apply { writeText("new") }
            PackSwap.replace(target, replacement)
            assertEquals("new", target.readText())
            assertFalse(replacement.exists())
            assertFalse(File(folder, "en-en.sqlite.old").exists())

            val missing = File(folder, "gone.tmp")
            runCatching { PackSwap.replace(target, missing) }
            assertEquals("a failed swap leaves the installed pack in place", "new", target.readText())

            val fresh = File(folder, "ja-ja.sqlite")
            PackSwap.replace(fresh, File(folder, "ja.tmp").apply { writeText("first") })
            assertEquals("first", fresh.readText())
        } finally {
            folder.deleteRecursively()
        }
    }

    @Test
    fun theAppTrustsOnlyDictpacksKey() {
        assertFalse(
            "a manifest signed with another key is rejected",
            DictionaryManifest.verify(manifestBytes, signature, DictionaryPacks.SIGNING_KEY),
        )
        assertTrue(DictionaryPacks.SIGNING_KEY.startsWith("MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE"))
    }

    private companion object {
        const val EN_SHA = "56ce607f9c6667fc9bdad0103939fa5c9499f8704b62e0784c8e1a4387a1b645"
        const val JA_SHA = "b0ab69e9ff54b48a035a82dabe1bbb3aed351c444d18da3d232203a375580c8d"
    }
}
