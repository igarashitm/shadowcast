package io.github.igarashitm.shadowcast.feed

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/** Validators from the last successful fetch, sent back so unchanged feeds cost almost nothing. */
data class FeedValidators(val etag: String? = null, val lastModified: String? = null)

sealed interface FetchResult {
    /**
     * [movedTo] is set when the server answered with permanent redirects only (301/308), so the
     * subscription should switch to the new address.
     */
    data class Fetched(val feed: ParsedFeed, val validators: FeedValidators, val movedTo: String?) : FetchResult

    data object NotModified : FetchResult
}

/**
 * Downloads and parses a feed. Requests are plain GETs with a generic User-Agent and no cookies or
 * identifiers (see the README's network section). Failures become [FeedException]s whose messages
 * say what went wrong and what to try.
 */
class FeedFetcher(private val client: OkHttpClient = defaultClient(), private val parser: FeedParser = FeedParser()) {
    suspend fun fetch(url: String, validators: FeedValidators = FeedValidators()): FetchResult =
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/rss+xml, application/atom+xml, application/xml;q=0.9, */*;q=0.8")
                .apply {
                    validators.etag?.let { header("If-None-Match", it) }
                    validators.lastModified?.let { header("If-Modified-Since", it) }
                }
                .build()
            val response = try {
                client.newCall(request).execute()
            } catch (e: IOException) {
                throw FeedException(
                    "Couldn't reach ${request.url.host}. Check your connection and the address, then try again.",
                    e,
                )
            }
            response.use { read(it) }
        }

    private fun read(response: Response): FetchResult {
        if (response.code == 304) return FetchResult.NotModified
        if (!response.isSuccessful) {
            val hint = when (response.code) {
                401, 403 -> "The server refused access; private or paid feeds aren't supported yet."
                404, 410 -> "The feed doesn't exist at this address. Check the URL."
                in 500..599 -> "The podcast's server has a problem. Try again later."
                else -> "Check the address and try again."
            }
            throw FeedException("The server answered ${response.code}. $hint")
        }
        val body = response.body
        if (body.contentLength() > MAX_FEED_BYTES) throw FeedException(TOO_LARGE)
        val feed = try {
            body.byteStream().let { LimitedInputStream(it, MAX_FEED_BYTES) }.use { stream ->
                parser.parse(stream, body.contentType()?.charset()?.name())
            }
        } catch (e: FeedException) {
            throw e
        } catch (e: IOException) {
            throw FeedException("The feed download was interrupted. Try again.", e)
        }
        return FetchResult.Fetched(
            feed = feed,
            validators = FeedValidators(response.header("ETag"), response.header("Last-Modified")),
            movedTo = permanentRedirectTarget(response),
        )
    }

    private fun permanentRedirectTarget(response: Response): String? {
        var prior = response.priorResponse ?: return null
        while (true) {
            if (prior.code != 301 && prior.code != 308) return null
            prior = prior.priorResponse ?: break
        }
        return response.request.url.toString()
    }

    private class LimitedInputStream(private val input: java.io.InputStream, private val limit: Long) :
        java.io.FilterInputStream(input) {
        private var count = 0L

        override fun read(): Int = input.read().also { if (it >= 0) count(1) }

        override fun read(b: ByteArray, off: Int, len: Int): Int = input.read(b, off, len).also {
            if (it >
                0
            ) {
                count(it.toLong())
            }
        }

        private fun count(n: Long) {
            count += n
            if (count > limit) throw FeedException(TOO_LARGE)
        }
    }

    companion object {
        const val USER_AGENT = "Shadowcast/0.1 (Android podcast app)"
        private const val MAX_FEED_BYTES = 30L * 1024 * 1024
        private const val TOO_LARGE = "This feed is larger than 30 MB, which Shadowcast can't handle yet."

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .callTimeout(90, TimeUnit.SECONDS)
            .build()
    }
}
