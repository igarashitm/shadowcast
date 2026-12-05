package io.github.igarashitm.shadowcast.feed

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

/**
 * Subscribes to an OPML file's feeds, a few at a time ([parallelism]): one feed failing (gone,
 * not a podcast) doesn't stop the others, and feeds already subscribed are skipped, so importing
 * the same file again adds only what's new.
 */
class OpmlImport(
    private val isSubscribed: suspend (url: String) -> Boolean,
    private val subscribe: suspend (url: String) -> Long,
    private val parallelism: Int = PARALLELISM,
) {
    /** What the import did: the [imported] podcasts' ids, how many were [skipped], and the [failed] feeds with why. */
    data class Outcome(val imported: List<Long>, val skipped: Int, val failed: List<Pair<OpmlFeed, Throwable>>)

    /** Imports [feeds]; [progress] gets the number done after each feed. */
    suspend fun run(feeds: List<OpmlFeed>, progress: (done: Int) -> Unit = {}): Outcome {
        val imported = mutableListOf<Long>()
        val failed = mutableListOf<Pair<OpmlFeed, Throwable>>()
        var skipped = 0
        var done = 0
        val lock = Mutex()
        val limit = Semaphore(parallelism)
        coroutineScope {
            for (feed in feeds) {
                launch {
                    limit.withPermit {
                        val result = try {
                            Result.success(if (isSubscribed(feed.url)) null else subscribe(feed.url))
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Result.failure(e)
                        }
                        lock.withLock {
                            result.onSuccess { id -> if (id == null) skipped++ else imported += id }
                            result.onFailure { e -> failed += feed to e }
                            done++
                            progress(done)
                        }
                    }
                }
            }
        }
        return Outcome(imported, skipped, failed)
    }

    private companion object {
        const val PARALLELISM = 4
    }
}
