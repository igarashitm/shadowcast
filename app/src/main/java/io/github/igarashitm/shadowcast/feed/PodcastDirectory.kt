package io.github.igarashitm.shadowcast.feed

import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** The podcast directories Add podcast can search (#71), in the order their results are trusted. */
enum class Directory(val displayName: String) {
    Apple("Apple Podcasts"),
    Fyyd("fyyd"),
    PodcastIndex("Podcast Index"),
}

/** A podcast directory searched by words. Each sends only the typed words (see the README's network section). */
interface PodcastDirectory {
    val directory: Directory

    /** Shows matching [query], in the directory's own order (its best match first). */
    suspend fun search(query: String): List<SearchResult>
}

/** GETs [request] and returns the body, with failures as [SearchException]s. */
internal suspend fun OkHttpClient.directoryGet(request: Request): String = withContext(Dispatchers.IO) {
    try {
        newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw SearchException(SearchError.DirectoryStatus(response.code))
            response.body.string()
        }
    } catch (e: SearchException) {
        throw e
    } catch (e: IOException) {
        throw SearchException(SearchError.Unreachable, e)
    }
}

/** Parses a directory's answer, with anything unexpected as a [SearchException]. */
internal inline fun <T> parseAnswer(parse: () -> T): T = try {
    parse()
} catch (e: Exception) {
    throw SearchException(SearchError.UnexpectedAnswer, e)
}
