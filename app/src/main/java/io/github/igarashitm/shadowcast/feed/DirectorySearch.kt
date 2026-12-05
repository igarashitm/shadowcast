package io.github.igarashitm.shadowcast.feed

import io.github.igarashitm.shadowcast.debug.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * Add podcast's search across the directories the user has on (#71): all are asked at once, each
 * answer is shown as it comes, and one directory failing doesn't hide the others. Apple gets the
 * query with its half-typed last word completed. A query every directory answered is kept for the
 * app's run, so typing it again shows it at once; a partial answer is asked again next time.
 *
 * The answers are collected without locks, so [search] runs on one thread (the main one, from a
 * view model), as the directories' own work moves to IO.
 */
class DirectorySearch(private val log: Logger = Logger.debugLog("Podcasts")) {
    private val cache = HashMap<String, Map<Directory, List<SearchResult>>>()

    sealed interface Outcome {
        /** Answers from the directories that answered; [failed] ones are named on the page. */
        data class Answered(val answers: Map<Directory, List<SearchResult>>, val failed: List<Directory>) : Outcome

        /** No directory answered; [reason] is the first that said why, null when none did. */
        data class Failed(val reason: SearchError?) : Outcome
    }

    /** The answers of every one of [enabled] to [query], when an earlier search got them all. */
    fun cached(query: String, enabled: List<PodcastDirectory>): Map<Directory, List<SearchResult>>? {
        val wanted = enabled.map { it.directory }.toSet()
        return cache[query]?.filterKeys { it in wanted }?.takeIf { it.size == wanted.size }
    }

    /**
     * Asks [enabled] for [query], Apple with [complete]'s completion of it when it has one. [progress] gets the
     * answers so far and the directories that failed so far, after each answer.
     */
    suspend fun search(
        query: String,
        enabled: List<PodcastDirectory>,
        complete: suspend (String) -> String?,
        progress: (Map<Directory, List<SearchResult>>, List<Directory>) -> Unit,
    ): Outcome {
        log.i("Searching ${enabled.joinToString { it.directory.displayName }} for \"$query\"")
        val appleQuery = if (enabled.any { it.directory == Directory.Apple }) complete(query) else null
        if (appleQuery != null) log.i("Search \"$query\" → Apple \"$appleQuery\"")
        val answers = LinkedHashMap<Directory, List<SearchResult>>()
        val failed = LinkedHashMap<Directory, SearchError?>()
        coroutineScope {
            for (directory in enabled) {
                launch {
                    try {
                        val asked = if (directory.directory == Directory.Apple) appleQuery ?: query else query
                        answers[directory.directory] = directory.search(asked)
                        progress(answers, failed.keys.toList())
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        log.w("${directory.directory.displayName} search for \"$query\" failed", e)
                        failed[directory.directory] = (e as? SearchException)?.reason
                    }
                }
            }
        }
        log.i(
            "Search \"$query\": " + answers.entries.joinToString { (d, r) -> "${d.displayName} ${r.size}" } +
                failed.keys.joinToString("") { ", ${it.displayName} failed" },
        )
        if (answers.isEmpty()) return Outcome.Failed(failed.values.firstNotNullOfOrNull { it })
        if (failed.isEmpty()) cache[query] = answers.toMap()
        return Outcome.Answered(answers.toMap(), failed.keys.toList())
    }
}
