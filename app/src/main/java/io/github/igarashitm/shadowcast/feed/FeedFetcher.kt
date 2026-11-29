package io.github.igarashitm.shadowcast.feed

import io.github.igarashitm.shadowcast.net.Http
import java.io.IOException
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
 * identifiers (see the README's network section). Failures become [FeedException]s whose
 * [FeedError] says what went wrong.
 */
class FeedFetcher(private val client: OkHttpClient = Http.client(), private val parser: FeedParser = FeedParser()) {
    suspend fun fetch(url: String, validators: FeedValidators = FeedValidators()): FetchResult =
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/rss+xml, application/atom+xml, application/xml;q=0.9, */*;q=0.8")
                .apply {
                    validators.etag?.let { header("If-None-Match", it) }
                    validators.lastModified?.let { header("If-Modified-Since", it) }
                }
                .build()
            val response = try {
                client.newCall(request).execute()
            } catch (e: IOException) {
                throw FeedException(FeedError.Unreachable(request.url.host), e)
            }
            response.use { read(it) }
        }

    private fun read(response: Response): FetchResult {
        if (response.code == 304) return FetchResult.NotModified
        if (!response.isSuccessful) throw FeedException(FeedError.HttpStatus(response.code))
        val body = response.body
        if (body.contentLength() > MAX_FEED_BYTES) throw FeedException(FeedError.TooLarge)
        val feed = try {
            body.byteStream().let { LimitedInputStream(it, MAX_FEED_BYTES) }.use { stream ->
                parser.parse(stream, body.contentType()?.charset()?.name())
            }
        } catch (e: FeedException) {
            throw e
        } catch (e: IOException) {
            throw FeedException(FeedError.Interrupted, e)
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
            if (count > limit) throw FeedException(FeedError.TooLarge)
        }
    }

    companion object {
        /** The text of [FeedError.TooLarge] (`library_feed_too_large`) names this limit; change both together. */
        private const val MAX_FEED_BYTES = 30L * 1024 * 1024
    }
}
