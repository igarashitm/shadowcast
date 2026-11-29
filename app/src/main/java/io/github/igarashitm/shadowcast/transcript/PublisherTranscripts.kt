package io.github.igarashitm.shadowcast.transcript

import io.github.igarashitm.shadowcast.language.Languages
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** Downloads a transcript the publisher links from the feed and turns it into segments. */
class PublisherTranscripts(private val client: OkHttpClient) {
    /** Loads the transcript at [url]; throws [IOException] with a readable message when it can't be used. */
    suspend fun load(url: String, type: String, language: String = Languages.ENGLISH): Loaded =
        withContext(Dispatchers.IO) {
            val format = PublisherTranscript.formatOf(type) ?: throw IOException("Unsupported transcript type $type")
            val text = fetch(url)
            val segments = try {
                PublisherTranscript.toSegments(format, PublisherTranscript.parse(format, text), language)
            } catch (e: Exception) {
                throw IOException("Couldn't read the ${format.label} transcript: ${e.message}", e)
            }
            Loaded(segments, PublisherTranscript.engine(format))
        }

    /** Loads an untimed (HTML or plain text) transcript at [url] as paragraphs ([TextTranscript]). */
    suspend fun loadText(url: String, type: String): List<TranscriptParagraph> = withContext(Dispatchers.IO) {
        if (!TextTranscript.isUntimed(type)) throw IOException("Unsupported transcript type $type")
        val paragraphs = TextTranscript.parse(type, fetch(url))
        if (paragraphs.isEmpty()) throw IOException("The transcript at $url has no text")
        paragraphs
    }

    private fun fetch(url: String): String {
        val request = Request.Builder().url(url).build()
        return client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("The transcript server answered ${response.code}")
            val body = response.body
            if (body.contentLength() > MAX_BYTES) throw IOException("The transcript is larger than 5 MB")
            val source = body.source()
            if (source.request(MAX_BYTES + 1L)) throw IOException("The transcript is larger than 5 MB")
            source.readString(body.contentType()?.charset() ?: Charsets.UTF_8)
        }
    }

    /** The transcript and the label shown as its source. */
    class Loaded(val segments: List<TranscriptSegment>, val engine: String)

    private companion object {
        const val MAX_BYTES = 5 * 1024 * 1024
    }
}
