package io.github.igarashitm.shadowcast.playback

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Base64
import io.github.igarashitm.shadowcast.container
import io.github.igarashitm.shadowcast.debug.DebugLog
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest
import okhttp3.Request

/**
 * Artwork for Android Auto's browse lists (#48), which accepts only content:// URIs: a podcast or
 * episode image URL becomes content://…artwork/<url, Base64>, and the first read downloads it
 * (https only, at most [MAX_BYTES]) through the app's HTTP client into the cache.
 *
 * The provider isn't exported: only an app it's granted to for a given URI can read it, which the
 * library session does for the browser it answers ([forBrowser]), so other apps can't make the app
 * fetch anything.
 */
class ArtworkProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val context = requireNotNull(context)
        val url = urlOf(uri) ?: throw FileNotFoundException("Not an artwork URI")
        val file = File(File(context.cacheDir, DIR).apply { mkdirs() }, hash(url))
        if (!file.exists()) download(context, url, file)
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    private fun download(context: Context, url: String, file: File) {
        val request = Request.Builder().url(url).build()
        val client = (context.applicationContext as android.app.Application).container.http
        client.newCall(request).execute().use { response ->
            val body = response.body
            if (!response.isSuccessful ||
                body.contentLength() > MAX_BYTES
            ) {
                throw FileNotFoundException("Artwork unavailable")
            }
            val bytes = body.source().apply { request(MAX_BYTES + 1) }.buffer
            if (bytes.size > MAX_BYTES) throw FileNotFoundException("Artwork too large")
            val partial = File(file.path + ".part")
            partial.writeBytes(bytes.readByteArray())
            partial.renameTo(file)
        }
    }

    override fun getType(uri: Uri): String = "image/*"

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        args: Array<out String>?,
        sort: String?,
    ): Cursor? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, args: Array<out String>?): Int = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?): Int = 0

    companion object {
        private const val DIR = "auto-artwork"
        private const val MAX_BYTES = 2L * 1024 * 1024

        private fun authority(context: Context) = "${context.packageName}.artwork"

        /** [url] as a content URI readable by [browser] (a package name), or null when it isn't https. */
        fun forBrowser(context: Context, url: String, browser: String): Uri? {
            val https = PlaybackItems.artworkUri(url).toString().takeIf { it.startsWith("https://") } ?: return null
            val encoded = Base64.encodeToString(
                https.toByteArray(),
                Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING,
            )
            val uri = Uri.Builder().scheme("content").authority(authority(context)).appendPath(encoded).build()
            runCatching { context.grantUriPermission(browser, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                .onFailure { DebugLog.w("Playback", "Couldn't grant artwork to $browser", it) }
            return uri
        }

        private fun urlOf(uri: Uri): String? = uri.lastPathSegment?.let {
            runCatching {
                String(Base64.decode(it, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING))
            }.getOrNull()
        }?.takeIf { it.startsWith("https://") }

        private fun hash(url: String): String =
            MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).take(16).joinToString("") {
                "%02x".format(it)
            }
    }
}
